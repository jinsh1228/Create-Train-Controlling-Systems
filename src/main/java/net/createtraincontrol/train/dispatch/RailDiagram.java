package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.simibubi.create.Create;
import com.simibubi.create.content.decoration.slidingDoor.DoorControl;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.createtraincontrol.lcd.train.StationDoors;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * Builds the line monitor's track diagram of one CFS physical route. Stations become columns in the order the route's
 * stopping patterns first visit them; each registered section is drawn between the columns of the stops it connects,
 * at its share of that leg's track length. The layout is kept until the configuration or the resolved track changes;
 * block occupancy, routes and signal aspects are read from Create on every call, on the server thread.
 */
final class RailDiagram {
    /** Where a train is: its front on the track, and the platform it stands at with the direction of its next leg. */
    record Where(RailSectionGraph.Point head, UUID station, Boolean outbound) { }

    /** A section drawn from {@code start} to {@code end} (columns) on a lane, in its own direction of travel. */
    record Placement(String key, RailSectionGraph.Path path, float start, float end, int lane, boolean outbound, boolean drawn,
                             Branch branch, double offset) {
        Placement(String key, RailSectionGraph.Path path, float start, float end, int lane, boolean outbound, boolean drawn) {
            this(key, path, start, end, lane, outbound, drawn, null, 0);
        }

        float x(double progress) {
            return (float) (start + (end - start) * progress);
        }

        Position position(double progress) {
            return branch == null ? new Position(x(progress), lane) : branch.position(offset + progress * path.length());
        }
    }

    record Position(float x, float lane) { }
    record Knot(double distance, Position position) { }
    private record Join(String from, String to, DispatchDiagram.Link link) { }
    private record Shared(double from, double to, double mainFrom, double mainTo) { }
    record Branch(List<Knot> knots) {
        Position position(double distance) {
            if (distance < knots.getFirst().distance() - 1e-4 || distance > knots.getLast().distance() + 1e-4) {
                return null; // The through path already supplies the track shared outside the two switches.
            }
            for (int i = 1; i < knots.size(); i++) {
                var next = knots.get(i);
                if (distance <= next.distance() + 1e-4) {
                    var prior = knots.get(i - 1);
                    if (next.distance() - prior.distance() < 1e-4) {
                        return next.position();
                    }
                    float t = (float) Math.clamp((distance - prior.distance()) / (next.distance() - prior.distance()), 0, 1);
                    return new Position(net.minecraft.util.Mth.lerp(t, prior.position().x(), next.position().x()),
                        net.minecraft.util.Mth.lerp(t, prior.position().lane(), next.position().lane()));
                }
            }
            return knots.getLast().position();
        }
    }

    record StationName(String key, String label) { }
    record PlatformSite(DispatchDiagram.Platform platform, UUID station, Vec3 diagramForward) {
        PlatformSite(DispatchDiagram.Platform platform) {
            this(platform, null, Vec3.ZERO);
        }

        int sides(StationDoors doors) {
            DoorControl mode = doors == null || station == null ? null : doors.mode(station);
            if (mode == null) {
                return DispatchDiagram.PLATFORM_UNKNOWN;
            }
            if (mode == DoorControl.ALL) {
                return DispatchDiagram.PLATFORM_BOTH;
            }
            if (mode == DoorControl.NONE) {
                return DispatchDiagram.PLATFORM_NONE;
            }
            if (diagramForward.horizontalDistanceSqr() < 1e-6) {
                return DispatchDiagram.PLATFORM_UNKNOWN;
            }
            // Use the same compass rounding as Create's sliding doors.
            var below = Direction.getNearest(-diagramForward.z, 0, diagramForward.x);
            var above = Direction.getNearest(diagramForward.z, 0, -diagramForward.x);
            if (mode.matches(below)) {
                return DispatchDiagram.PLATFORM_BELOW;
            }
            return mode.matches(above) ? DispatchDiagram.PLATFORM_ABOVE : DispatchDiagram.PLATFORM_NONE;
        }
    }
    record Meeting(String before, String after, String alternateArrival, String alternateDeparture) { }
    record Reversal(String arrival, String departure) { }
    record TurnbackTrack(UUID platform, String arrival, String departure) { }
    record Topology(List<Meeting> meetings, List<Reversal> switches, Set<UUID> reversals, List<TurnbackTrack> turnbacks,
                    Set<UUID> sidings, boolean complexTracks, Set<UUID> passOnly) {
        static final Topology EMPTY = new Topology(List.of(), List.of(), Set.of(), List.of(), Set.of(), false, Set.of());
    }
    private record TurnbackStem(double distance, Position position, boolean opposite) { }
    private record Fork(double at, float column, int lane, boolean trim) { }

    private record Geometry(Object config, Object paths, Object stations, Object names, String route, List<String> columns,
                            List<Placement> placements, List<DispatchDiagram.Link> links, List<PlatformSite> platforms,
                            Topology topology, StationTrackDiagram.Layout physical, List<Crossover> crossovers) {
        Geometry(Object config, Object paths, Object stations, Object names, String route, List<String> columns, List<Placement> placements,
                 List<DispatchDiagram.Link> links, List<PlatformSite> platforms, Topology topology, StationTrackDiagram.Layout physical) {
            this(config, paths, stations, names, route, columns, placements, links, platforms, topology, physical, RailDiagram.crossovers(placements));
        }
    }

    /** Track joining two drawn lanes that no registered section runs over, such as a crossover between double-track mains. */
    record Crossover(Position from, Position to, TrackEdge edge) { }
    private record OnTrack(Placement placement, double progress) { }
    /** Longest unregistered track followed between two drawn lanes; longer detours are other lines, not crossovers. */
    static final double CROSSOVER_REACH = 96;

    private static final float TURNOUT = .1f, PLATFORM = .14f;
    private static final int CACHED_ROUTES = 16;
    private static final Map<String, Geometry> cache = new LinkedHashMap<>(CACHED_ROUTES, .75f, true);

    private RailDiagram() { }

    static DispatchDiagram build(RailServiceConfig config, Map<String, RailSectionGraph.Path> paths, Map<UUID, GlobalStation> stations,
                                 String route, List<Where> trains) {
        return build(config, paths, stations, Map.of(), route, trains);
    }

    static DispatchDiagram build(RailServiceConfig config, Map<String, RailSectionGraph.Path> paths, Map<UUID, GlobalStation> stations,
                                 Map<UUID, StationName> names, String route, List<Where> trains) {
        return build(config, paths, stations, names, route, trains, Topology.EMPTY, null);
    }

    static DispatchDiagram build(RailServiceConfig config, Map<String, RailSectionGraph.Path> paths, Map<UUID, GlobalStation> stations,
                                 Map<UUID, StationName> names, String route, List<Where> trains, Topology topology, StationDoors doors) {
        var geometry = cachedGeometry(config, paths, stations, names, route, topology);
        if (geometry.columns().isEmpty() || geometry.placements().isEmpty()) {
            return DispatchDiagram.EMPTY;
        }
        var segments = new ArrayList<DispatchDiagram.Segment>();
        var signals = new LinkedHashSet<DispatchDiagram.Signal>();
        var links = new ArrayList<>(geometry.links());
        for (var placement : geometry.placements()) {
            blocks(placement, geometry.physical() != null, segments, links, signals);
        }
        for (var crossover : geometry.crossovers()) {
            var edge = crossover.edge();
            UUID group = edge.getEdgeData().getGroupAtPosition(geometry.placements().getFirst().path().graph(), edge.getLength() / 2);
            var data = group == null ? null : Create.RAILWAYS.signalEdgeGroups.get(group);
            piece(crossover.from(), crossover.to(), state(group), data == null || data.fallbackGroup ? null : group, segments, links);
        }
        var marks = new ArrayList<DispatchDiagram.Mark>();
        for (int i = 0; i < trains.size() && marks.size() < DispatchDiagram.MAX_MARKS; i++) {
            var mark = mark(geometry, i, trains.get(i), stations, names);
            if (mark != null) {
                marks.add(mark);
            }
        }
        var labels = new HashMap<String, String>();
        names.values().forEach(name -> labels.put(name.key(), name.label()));
        var switches = topology.reversals().stream().map(id -> name(id, stations, names)).collect(java.util.stream.Collectors.toSet());
        var captions = geometry.columns().stream().map(key -> labels.getOrDefault(key, key)).toList();
        var platforms = geometry.platforms().stream().filter(site -> site.station() == null || !topology.passOnly().contains(site.station())).map(site -> {
            var platform = site.platform();
            boolean reversal = site.station() == null ? switches.contains(platform.name()) : topology.reversals().contains(site.station());
            int sides = site.station() != null && topology.sidings().contains(site.station()) ? DispatchDiagram.PLATFORM_NONE : site.sides(doors);
            return new DispatchDiagram.Platform(platform.x0(), platform.x1(), platform.lane(),
                labels.getOrDefault(platform.name(), platform.name()), platform.reversal() || reversal, sides);
        }).distinct().toList();
        return new DispatchDiagram(captions.size(), captions, limit(segments, DispatchDiagram.MAX_SEGMENTS),
            limit(links, DispatchDiagram.MAX_LINKS), platforms, List.copyOf(signals), List.copyOf(marks), geometry.physical() != null);
    }

    private static <T> List<T> limit(List<T> values, int max) {
        return List.copyOf(values.size() > max ? values.subList(0, max) : values);
    }

    static List<Placement> tracks(RailServiceConfig config, Map<String, RailSectionGraph.Path> paths,
                                  Map<UUID, GlobalStation> stations, Map<UUID, StationName> names, String route, Topology topology) {
        return cachedGeometry(config, paths, stations, names, route, topology).placements();
    }

    private static synchronized Geometry cachedGeometry(RailServiceConfig config, Map<String, RailSectionGraph.Path> paths,
                                                         Map<UUID, GlobalStation> stations, Map<UUID, StationName> names, String route,
                                                         Topology topology) {
        var geometry = cache.get(route);
        if (geometry == null || geometry.config() != config || geometry.paths() != paths || geometry.stations() != stations
                || geometry.names() != names || geometry.topology() != topology) {
            geometry = geometry(config, paths, stations, names, route, topology);
            cache.put(route, geometry);
            if (cache.size() > CACHED_ROUTES) {
                cache.remove(cache.keySet().iterator().next());
            }
        }
        return geometry;
    }

    // ---- layout, kept per configuration and resolved track ----

    private static Geometry geometry(RailServiceConfig config, Map<String, RailSectionGraph.Path> paths, Map<UUID, GlobalStation> stations,
                                     Map<UUID, StationName> names, String route, Topology topology) {
        var patterns = config.patterns().values().stream()
            .filter(pattern -> pattern.calls().stream().anyMatch(call -> call.route().equals(route)))
            .sorted(Comparator.comparingLong((RailServiceConfig.Pattern pattern) -> -pattern.calls().stream()
                .filter(call -> call.route().equals(route)).count()).thenComparing(RailServiceConfig.Pattern::key))
            .toList();
        var columns = new ArrayList<String>();
        for (var pattern : patterns) {
            // A round trip is read from each turnback, so stations served in only one direction get a column too.
            var calls = pattern.calls();
            var starts = pattern.cyclic() ? java.util.stream.IntStream.range(0, calls.size()).filter(i -> calls.get(i).turnback()).boxed().toList()
                : List.<Integer>of();
            for (int start : starts.isEmpty() ? List.of(0) : starts) {
                merge(columns, outbound(pattern, start, route, stations, names));
            }
        }
        if (columns.size() > LineDispatch.MAX_STOPS) {
            columns.subList(LineDispatch.MAX_STOPS, columns.size()).clear();
        }
        var single = new HashMap<String, Boolean>();
        config.singleTracks().values().forEach(pair -> {
            single.put(pair.forward(), true);
            single.put(pair.reverse(), false);
        });
        var placed = new HashMap<String, Placement>();
        var order = new ArrayList<Placement>();
        var joins = new ArrayList<Join>();
        var localPaths = new LinkedHashMap<String, Placement>();
        var departures = new HashMap<String, Boolean>();
        for (var pattern : patterns) {
            var calls = pattern.calls();
            for (int i = 0; i < calls.size(); i++) {
                var call = calls.get(i);
                if (!call.route().equals(route) || i + 1 == calls.size() && !pattern.cyclic()) {
                    continue;
                }
                var next = calls.get((i + 1) % calls.size());
                int a = columns.indexOf(name(call.station(), stations, names)), b = columns.indexOf(name(next.station(), stations, names));
                if (a < 0 || b < 0) {
                    continue;
                }
                if (a == b) {
                    for (String key : call.sections()) {
                        var path = paths.get(key);
                        if (path != null) {
                            localPaths.putIfAbsent(key, new Placement(key, path, a, b, DispatchDiagram.SINGLE, true, true));
                        }
                    }
                    continue;
                }
                departures.putIfAbsent(name(call.station(), stations, names) + "/" + (b > a), b > a);
                leg(config, paths, call.sections(), a, b, single, placed, order, joins);
            }
        }
        for (var pattern : patterns) {
            var calls = pattern.calls();
            for (int i = 0; i < calls.size() - (pattern.cyclic() ? 0 : 1); i++) {
                var first = calls.get(i);
                var second = calls.get((i + 1) % calls.size());
                if (!first.route().equals(route) || !second.route().equals(route) || first.sections().isEmpty() || second.sections().isEmpty()) {
                    continue;
                }
                var entering = placed.get(first.sections().getLast());
                var leaving = placed.get(second.sections().getFirst());
                if (entering != null && leaving != null && RailSectionGraph.joins(entering.path(), leaving.path())) {
                    transition(entering, leaving, joins);
                }
            }
        }
        // Editor-authored sections can meet at a station before any service stops there.
        var authored = order.stream().filter(placement -> {
            var section = config.sections().get(placement.key());
            return section != null && section.anchors().isEmpty();
        }).toList();
        var departuresByColumn = new HashMap<Float, List<Placement>>();
        for (var placement : authored) {
            departuresByColumn.computeIfAbsent(placement.start(), ignored -> new ArrayList<>()).add(placement);
        }
        for (var entering : authored) {
            for (var leaving : departuresByColumn.getOrDefault(entering.end(), List.of())) {
                if (entering.lane() != leaving.lane() && RailSectionGraph.joins(entering.path(), leaving.path())) {
                    transition(entering, leaving, joins);
                }
            }
        }
        boolean complex = topology.complexTracks() || !topology.passOnly().isEmpty() || !localPaths.isEmpty()
            || topology.turnbacks().stream().anyMatch(bay -> {
                var arrival = placed.get(bay.arrival());
                var departure = placed.get(bay.departure());
                return arrival != null && departure != null && !RailSectionGraph.opposite(arrival.path(), departure.path());
            });
        if (!complex && names.size() >= 3 && topology.meetings().isEmpty() && topology.switches().isEmpty()) {
            var groups = new HashMap<String, Integer>();
            names.values().forEach(station -> groups.merge(station.key(), 1, Integer::sum));
            complex = topology.turnbacks().isEmpty() && groups.values().stream().anyMatch(count -> count >= 3);
        }
        boolean readStationTracks = !names.isEmpty() && topology.meetings().isEmpty() && topology.switches().isEmpty();
        if (complex || readStationTracks || !topology.turnbacks().isEmpty()) {
            var routes = new ArrayList<>(order);
            localPaths.values().stream().filter(part -> !placed.containsKey(part.key())).forEach(routes::add);
            var physicalColumns = new ArrayList<>(columns);
            var physical = StationTrackDiagram.build(routes, physicalColumns, stations, names, topology, complex);
            if (physical != null && !physical.tracks().isEmpty()) {
                return new Geometry(config, paths, stations, names, route, List.copyOf(physicalColumns), physical.tracks(), List.of(),
                    limit(physical.platforms(), DispatchDiagram.MAX_PLATFORMS), topology, physical);
            }
        }
        var geometries = new HashMap<String, Placement>();
        meetingTracks(topology.meetings(), placed, geometries);
        switchbackTracks(topology.switches(), placed, geometries);
        // A configured refuge can be shown even when only one of its two routes occurs in a timetable.
        for (var refuge : config.refuges()) {
            var through = placed.get(refuge.through());
            var loop = placed.get(refuge.platform());
            if (through == null && loop == null || paths.get(refuge.through()) == null || paths.get(refuge.platform()) == null) {
                continue;
            }
            boolean outbound = through == null ? loop.outbound() : through.outbound();
            int mainLane = outbound ? DispatchDiagram.OUT_MAIN : DispatchDiagram.IN_MAIN;
            int loopLane = outbound ? DispatchDiagram.OUT_LOOP : DispatchDiagram.IN_LOOP;
            if (through == null) {
                through = new Placement(refuge.through(), paths.get(refuge.through()), Float.NaN, Float.NaN, mainLane, outbound, true);
            }
            if (loop == null) {
                loop = new Placement(refuge.platform(), paths.get(refuge.platform()), Float.NaN, Float.NaN, loopLane, outbound, true);
            }
            var candidates = new ArrayList<>(order);
            for (var section : config.sections().values()) {
                var path = paths.get(section.key());
                if (section.role() == RailServiceConfig.Role.MAIN && (section.route().isEmpty() || section.route().equals(route))
                        && !placed.containsKey(section.key()) && path != null && path.graph() == through.path().graph()) {
                    candidates.add(new Placement(section.key(), path, Float.NaN, Float.NaN, mainLane, outbound, true));
                }
            }
            passingTrack(loop, through, candidates, geometries);
        }
        for (var loop : order) {
            if (config.sections().get(loop.key()).role() != RailServiceConfig.Role.REFUGE || geometries.containsKey(loop.key())
                    || config.refuges().stream().anyMatch(refuge -> refuge.platform().equals(loop.key()))) {
                continue;
            }
            for (var candidate : order) {
                if (config.sections().get(candidate.key()).role() == RailServiceConfig.Role.THROUGH
                        && passingTrack(loop, candidate, order, geometries)) {
                    break;
                }
            }
        }
        if (!topology.meetings().isEmpty() || !topology.switches().isEmpty()) {
            for (var pair : config.singleTracks().values()) {
                mirrorBranch(pair.forward(), pair.reverse(), placed, geometries);
                mirrorBranch(pair.reverse(), pair.forward(), placed, geometries);
            }
        }
        var bayPlatforms = turnbackTracks(topology.turnbacks(), placed, geometries);
        var meetingParts = topology.meetings().stream()
            .flatMap(meeting -> java.util.stream.Stream.of(meeting.before(), meeting.after(), meeting.alternateArrival(), meeting.alternateDeparture()))
            .map(geometries::get).filter(RailDiagram::branchPlacement).distinct().toList();
        var redundant = new HashSet<String>();
        if (!meetingParts.isEmpty()) {
            for (var placement : order) {
                if (!geometries.containsKey(placement.key()) && meetingCovers(placement.path(), meetingParts)) {
                    redundant.add(placement.key());
                }
            }
        }
        var links = joins.stream().filter(join -> !redundant.contains(join.from()) && !redundant.contains(join.to())
            && !branchPlacement(geometries.get(join.from())) && !branchPlacement(geometries.get(join.to())))
            .map(Join::link).distinct().toList();
        order.removeIf(placement -> redundant.contains(placement.key()));
        order.replaceAll(placement -> geometries.getOrDefault(placement.key(), placement));
        geometries.values().stream().filter(placement -> !placed.containsKey(placement.key())).sorted(Comparator.comparing(Placement::key)).forEach(order::add);
        var platforms = platforms(config, columns, order, stations, names, departures, bayPlatforms);
        return new Geometry(config, paths, stations, names, route, List.copyOf(columns), List.copyOf(order),
            limit(links, DispatchDiagram.MAX_LINKS), limit(platforms, DispatchDiagram.MAX_PLATFORMS), topology, null);
    }

    private static void meetingTracks(List<Meeting> meetings, Map<String, Placement> placed, Map<String, Placement> geometries) {
        var starts = new HashMap<String, Fork>();
        var ends = new HashMap<String, Fork>();
        for (var meeting : meetings) {
            var before = placed.get(meeting.before());
            var after = placed.get(meeting.after());
            var arrive = placed.get(meeting.alternateArrival());
            var leave = placed.get(meeting.alternateDeparture());
            if (before == null || after == null || arrive == null || leave == null) {
                continue;
            }
            double left = commonPrefix(before.path(), RailSectionGraph.reverse(leave.path()));
            double right = commonPrefix(arrive.path(), RailSectionGraph.reverse(after.path()));
            float forkLeft = meetingFork(before.end(), before.start(), before.x(left / before.path().length()));
            float forkRight = meetingFork(after.start(), after.end(), after.x(1 - right / after.path().length()));
            int primary = before.outbound() ? DispatchDiagram.OUT_MAIN : DispatchDiagram.IN_MAIN;
            int alternative = before.outbound() ? DispatchDiagram.IN_MAIN : DispatchDiagram.OUT_MAIN;
            ends.put(before.key(), new Fork(left, forkLeft, primary, false));
            starts.put(after.key(), new Fork(after.path().length() - right, forkRight, primary, false));
            ends.put(arrive.key(), new Fork(right, forkRight, alternative, true));
            starts.put(leave.key(), new Fork(leave.path().length() - left, forkLeft, alternative, true));
        }
        placed.forEach((key, placement) -> {
            var start = starts.get(key);
            var end = ends.get(key);
            if (start == null && end == null || start != null && end != null && start.at() >= end.at()) {
                return;
            }
            var knots = new ArrayList<Knot>();
            if (start == null) {
                knots.add(new Knot(0, new Position(placement.start(), DispatchDiagram.SINGLE)));
            } else {
                knots.add(new Knot(0, new Position(placement.start(), start.lane())));
                addFork(knots, start, placement.start(), 0);
            }
            double length = placement.path().length();
            if (end == null) {
                if (start == null || !start.trim()) {
                    knots.add(new Knot(length, new Position(placement.end(), DispatchDiagram.SINGLE)));
                }
            } else {
                addFork(knots, end, placement.end(), length);
                knots.add(new Knot(length, new Position(placement.end(), end.lane())));
            }
            if (end != null && end.trim()) {
                knots.removeFirst();
            }
            geometries.put(key, new Placement(key, placement.path(), placement.start(), placement.end(), placement.lane(),
                placement.outbound(), placement.drawn(), new Branch(List.copyOf(knots)), 0));
        });
    }

    private static boolean meetingCovers(RailSectionGraph.Path path, List<Placement> meeting) {
        for (var range : path.ranges().values()) {
            var edge = range.edge();
            var reverse = path.graph().getConnectionsFrom(edge.node2).get(edge.node1);
            var spans = new ArrayList<double[]>();
            for (var placement : meeting) {
                var forward = placement.path().ranges().get(edge);
                if (forward != null) {
                    spans.add(new double[]{forward.from(), forward.to()});
                }
                var backward = reverse == null ? null : placement.path().ranges().get(reverse);
                if (backward != null) {
                    spans.add(new double[]{edge.getLength() - backward.to(), edge.getLength() - backward.from()});
                }
            }
            spans.sort(Comparator.comparingDouble(span -> span[0]));
            double covered = range.from();
            for (var span : spans) {
                if (span[0] > covered + .001) {
                    break;
                }
                covered = Math.max(covered, span[1]);
            }
            if (covered < range.to() - .001) {
                return false;
            }
        }
        return true;
    }

    private static float meetingFork(float station, float neighbour, float actual) {
        // Leave space for the station label and keep adjacent passing loops apart.
        float span = Math.abs(neighbour - station);
        return station + Math.signum(neighbour - station) * Math.clamp(Math.abs(actual - station), span * .40f, span * .48f);
    }

    private static void addFork(List<Knot> knots, Fork fork, float platform, double distance) {
        var tip = new Knot(fork.at(), new Position(fork.column(), DispatchDiagram.SINGLE));
        var branch = new Knot(fork.at() + (distance - fork.at()) * .35, new Position(
            fork.column() + (platform - fork.column()) * .35f, fork.lane()));
        if (distance < fork.at()) {
            knots.add(branch);
            knots.add(tip);
        } else {
            knots.add(tip);
            knots.add(branch);
        }
    }

    private static double commonPrefix(RailSectionGraph.Path first, RailSectionGraph.Path second) {
        if (second == null) {
            return 0;
        }
        double distance = 0;
        for (var edge : RailSectionGraph.edges(first)) {
            var a = first.ranges().get(edge);
            var b = second.ranges().get(edge);
            if (b == null || Math.abs(a.from() - b.from()) > .05 || Math.abs(a.offset() - b.offset()) > .05) {
                break;
            }
            distance += Math.min(a.to(), b.to()) - a.from();
            if (Math.abs(a.to() - b.to()) > .05) {
                break;
            }
        }
        return distance;
    }

    private static void switchbackTracks(List<Reversal> switches, Map<String, Placement> placed, Map<String, Placement> geometries) {
        for (var reversal : switches) {
            var arrival = placed.get(reversal.arrival());
            var departure = placed.get(reversal.departure());
            if (arrival == null || departure == null || geometries.containsKey(arrival.key()) || geometries.containsKey(departure.key())) {
                continue;
            }
            double length = arrival.path().length();
            double returning = departure.path().length();
            double shared = commonPrefix(departure.path(), RailSectionGraph.reverse(arrival.path()));
            if (shared < .05 || length - shared < .05 || returning - shared < .05) {
                continue;
            }
            float sign = Math.signum(arrival.end() - arrival.start());
            float platform = arrival.end();
            float fork = platform - sign * .30f;
            int lane = arrival.outbound() ? DispatchDiagram.OUT_LOOP : DispatchDiagram.IN_LOOP;
            var stem = new Position(fork, arrival.lane());
            var bend = new Position(platform - sign * .19f, lane);
            var stop = new Position(platform, lane);
            geometries.put(arrival.key(), withKnots(arrival, List.of(new Knot(0, new Position(arrival.start(), arrival.lane())),
                new Knot(length - shared, stem), new Knot(length - shared * .65, bend), new Knot(length, stop))));
            geometries.put(departure.key(), withKnots(departure, List.of(new Knot(0, stop), new Knot(shared * .65, bend),
                new Knot(shared, stem), new Knot(returning, new Position(departure.end(), departure.lane())))));
        }
    }

    /** Places each branch on the side (or in between the main tracks) indicated by the platform's real position. */
    private static Set<UUID> turnbackTracks(List<TurnbackTrack> turnbacks, Map<String, Placement> placed, Map<String, Placement> geometries) {
        var bayKeys = new HashSet<String>();
        turnbacks.forEach(bay -> {
            bayKeys.add(bay.arrival());
            bayKeys.add(bay.departure());
        });
        var main = placed.values().stream().filter(part -> !bayKeys.contains(part.key()))
            .map(part -> geometries.getOrDefault(part.key(), part)).sorted(Comparator.comparing(Placement::key)).toList();
        var drawn = new HashSet<UUID>();
        for (var bay : turnbacks) {
            var arrival = placed.get(bay.arrival());
            var departure = placed.get(bay.departure());
            if (arrival == null || departure == null || arrival.end() != departure.start()
                    || geometries.containsKey(arrival.key()) || geometries.containsKey(departure.key())) {
                continue;
            }
            float column = arrival.end();
            var in = turnbackStem(arrival, column, true, main);
            var out = turnbackStem(departure, column, false, main);
            if (in == null || out == null || arrival.path().length() - in.distance() < .05 || out.distance() < .05) {
                continue;
            }
            int lane = turnbackLane(arrival, column, main);
            float direction = Math.signum(arrival.end() - arrival.start());
            var platform = new Position(column, lane);
            var entering = branchFork(in.position(), column, arrival.start());
            boolean sameRail = RailSectionGraph.opposite(arrival.path(), departure.path());
            var leaving = sameRail ? entering : branchFork(out.position(), column, departure.end());
            float neck = column - direction * Math.min(.20f,
                Math.min(Math.abs(entering.x() - column), Math.abs(leaving.x() - column)) * .65f);
            var flat = new Position(neck, lane);
            double end = arrival.path().length();
            var arrivalKnots = List.of(new Knot(in.distance(), entering),
                new Knot(in.distance() + (end - in.distance()) * .45, flat), new Knot(end, platform));
            geometries.put(arrival.key(), withKnots(arrival, arrivalKnots, true));
            var departureKnots = sameRail
                ? arrivalKnots.reversed().stream().map(knot -> new Knot(end - knot.distance(), knot.position())).toList()
                : List.of(new Knot(0, platform), new Knot(out.distance() * .55, flat), new Knot(out.distance(), leaving));
            geometries.put(departure.key(), withKnots(departure, departureKnots, !sameRail));
            drawn.add(bay.platform());
        }
        return Set.copyOf(drawn);
    }

    private static Position branchFork(Position stem, float station, float neighbour) {
        float width = Math.abs(station - neighbour);
        float gap = Math.clamp(Math.abs(stem.x() - station), width * .32f, width * .72f);
        return new Position(station + Math.signum(neighbour - station) * gap, stem.lane());
    }

    private static TurnbackStem turnbackStem(Placement branch, float column, boolean arriving, List<Placement> main) {
        TurnbackStem best = null;
        for (var section : main) {
            if (section.path().graph() != branch.path().graph() || section.start() != column && section.end() != column) {
                continue;
            }
            var graph = branch.path().graph();
            for (var onBranch : branch.path().ranges().values()) {
                var edge = onBranch.edge();
                var onMain = section.path().ranges().get(edge);
                boolean reverse = onMain == null;
                if (reverse) {
                    var opposite = graph.getConnectionsFrom(edge.node2).get(edge.node1);
                    onMain = opposite == null ? null : section.path().ranges().get(opposite);
                }
                if (onMain == null) {
                    continue;
                }
                double from = Math.max(onBranch.from(), reverse ? edge.getLength() - onMain.to() : onMain.from());
                double to = Math.min(onBranch.to(), reverse ? edge.getLength() - onMain.from() : onMain.to());
                if (to - from < .05) {
                    continue;
                }
                double junction = arriving ? to : from;
                double at = onBranch.offset() + junction - onBranch.from();
                if (best != null) {
                    double nearer = arriving ? at - best.distance() : best.distance() - at;
                    if (nearer < -.001 || nearer <= .001 && (!best.opposite() || reverse)) {
                        continue;
                    }
                }
                var point = new RailSectionGraph.Point(onMain.edge(), reverse ? edge.getLength() - junction : junction);
                var position = section.position(section.path().progress(point));
                if (position != null) {
                    best = new TurnbackStem(at, position, reverse);
                }
            }
        }
        return best;
    }

    private static int turnbackLane(Placement arrival, float column, List<Placement> main) {
        var end = arrival.path().exit();
        Vec3 bay = point(end);
        Vec3 direction = end.edge().getDirectionAt(end.distance() / end.edge().getLength()).multiply(1, 0, 1).normalize();
        var across = new Vec3(-direction.z, 0, direction.x);
        Double upper = null, lower = null;
        for (var placement : main) {
            double progress = placement.end() == column ? 1 : placement.start() == column ? 0 : -1;
            if (progress < 0 || placement.path().graph() != arrival.path().graph()) {
                continue;
            }
            var position = placement.position(progress);
            if (position == null) {
                continue;
            }
            double lateral = point(progress == 1 ? placement.path().exit() : placement.path().entry()).subtract(bay).dot(across);
            if (position.lane() == DispatchDiagram.OUT_MAIN && (upper == null || Math.abs(lateral) < Math.abs(upper))) {
                upper = lateral;
            } else if (position.lane() == DispatchDiagram.IN_MAIN && (lower == null || Math.abs(lateral) < Math.abs(lower))) {
                lower = lateral;
            }
        }
        if (upper != null && lower != null && Math.abs(upper - lower) > .05) {
            double between = -upper / (lower - upper);
            return between < 0 ? DispatchDiagram.OUT_LOOP : between > 1 ? DispatchDiagram.IN_LOOP : DispatchDiagram.SINGLE;
        }
        return arrival.outbound() ? DispatchDiagram.OUT_LOOP : DispatchDiagram.IN_LOOP;
    }

    private static Vec3 point(RailSectionGraph.Point point) {
        return point.edge().getPosition(null, point.distance() / point.edge().getLength());
    }

    private static Placement withKnots(Placement placement, List<Knot> knots) {
        return withKnots(placement, knots, placement.drawn());
    }

    private static Placement withKnots(Placement placement, List<Knot> knots, boolean drawn) {
        return new Placement(placement.key(), placement.path(), placement.start(), placement.end(), placement.lane(),
            placement.outbound(), drawn, new Branch(knots), 0);
    }

    private static void mirrorBranch(String forward, String backward, Map<String, Placement> placed, Map<String, Placement> geometries) {
        var original = geometries.get(forward);
        var opposite = placed.get(backward);
        if (!branchPlacement(original) || opposite == null || geometries.containsKey(backward)
                || !RailSectionGraph.opposite(original.path(), opposite.path())) {
            return;
        }
        double end = opposite.path().length() + original.offset();
        var knots = original.branch().knots().reversed().stream().map(knot -> new Knot(end - knot.distance(), knot.position())).toList();
        geometries.put(backward, withKnots(opposite, knots));
    }

    private static boolean branchPlacement(Placement placement) {
        return placement != null && placement.branch() != null;
    }

    /** Follow contiguous directed sections across station calls until we reach both ends of the through path. */
    private static List<Placement> reach(Placement loop, Placement through, List<Placement> placements, boolean before) {
        var previous = new HashMap<Placement, Placement>();
        var queue = new ArrayDeque<Placement>();
        queue.add(loop);
        previous.put(loop, null);
        var target = before ? through.path().entry() : through.path().exit();
        while (!queue.isEmpty()) {
            var current = queue.removeFirst();
            var point = before ? current.path().entry() : current.path().exit();
            if (samePoint(point, target)) {
                var result = new ArrayList<Placement>();
                for (var step = current; step != loop; step = previous.get(step)) {
                    result.add(step);
                }
                return before ? result : result.reversed();
            }
            for (var step : placements) {
                if (step == through || previous.containsKey(step) || step.lane() != through.lane() && step.lane() != loop.lane()) {
                    continue;
                }
                if (before ? RailSectionGraph.joins(step.path(), current.path()) : RailSectionGraph.joins(current.path(), step.path())) {
                    previous.put(step, current);
                    queue.addLast(step);
                }
            }
        }
        return null;
    }

    private static boolean samePoint(RailSectionGraph.Point a, RailSectionGraph.Point b) {
        if (a.edge() == b.edge()) {
            return Math.abs(a.distance() - b.distance()) < .05;
        }
        var node = endpoint(a);
        return node != null && node == endpoint(b);
    }

    private static com.simibubi.create.content.trains.graph.TrackNode endpoint(RailSectionGraph.Point point) {
        if (point.distance() < .05) {
            return point.edge().node1;
        }
        return point.edge().getLength() - point.distance() < .05 ? point.edge().node2 : null;
    }

    private static boolean passingTrack(Placement loop, Placement through, List<Placement> placements, Map<String, Placement> result) {
        if (loop.outbound() != through.outbound() || loop.path().graph() != through.path().graph() || result.containsKey(through.key())) {
            return false;
        }
        var before = reach(loop, through, placements, true);
        var after = reach(loop, through, placements, false);
        if (before == null || after == null) {
            return false;
        }
        var parts = new ArrayList<>(before);
        parts.add(loop);
        parts.addAll(after);
        if (parts.stream().anyMatch(part -> result.containsKey(part.key()))) {
            return false;
        }
        var shared = new ArrayList<Shared>();
        double length = 0, platformStart = 0, platformEnd = 0;
        for (var part : parts) {
            for (var range : part.path().ranges().values()) {
                var main = through.path().ranges().get(range.edge());
                if (main == null) {
                    continue;
                }
                double from = Math.max(range.from(), main.from()), to = Math.min(range.to(), main.to());
                if (to > from) {
                    double local = length + range.offset() - range.from(), trunk = main.offset() - main.from();
                    shared.add(new Shared(local + from, local + to, trunk + from, trunk + to));
                }
            }
            if (part == loop) {
                platformStart = length;
                platformEnd = length + part.path().length();
            }
            length += part.path().length();
        }
        shared.sort(Comparator.comparingDouble(Shared::from));
        double fork = 0, merge = length, mainFork = 0, mainMerge = through.path().length();
        for (var onBoth : shared) {
            if (onBoth.from() > fork + .05 || Math.abs(onBoth.mainFrom() - mainFork) > .05) {
                break;
            }
            fork = onBoth.to();
            mainFork = onBoth.mainTo();
        }
        for (var onBoth : shared.reversed()) {
            if (onBoth.to() < merge - .05 || Math.abs(onBoth.mainTo() - mainMerge) > .05) {
                break;
            }
            merge = onBoth.from();
            mainMerge = onBoth.mainFrom();
        }
        float first = Float.isFinite(parts.getFirst().start()) ? parts.getFirst().start() : through.start();
        float last = Float.isFinite(parts.getLast().end()) ? parts.getLast().end() : through.end();
        if (!Float.isFinite(first) || !Float.isFinite(last)) {
            return false;
        }
        var aligned = new Placement(through.key(), through.path(), first, last, through.lane(), through.outbound(), true);
        double middle = merge - fork;
        float start = aligned.x(mainFork / through.path().length()), end = aligned.x(mainMerge / through.path().length());
        if (middle < .05 || Math.abs(end - start) < .01f) {
            return false;
        }
        float inset = Math.min(TURNOUT, Math.abs(end - start) / 3) * Math.signum(end - start);
        double enter = Math.clamp(platformStart, fork + middle * .05, fork + middle / 3);
        double leave = Math.clamp(platformEnd, merge - middle / 3, merge - middle * .05);
        var branch = new Branch(List.of(new Knot(fork, new Position(start, through.lane())), new Knot(enter, new Position(start + inset, loop.lane())),
            new Knot(leave, new Position(end - inset, loop.lane())), new Knot(merge, new Position(end, through.lane()))));
        result.put(through.key(), aligned);
        double offset = 0;
        for (var part : parts) {
            result.put(part.key(), new Placement(part.key(), part.path(), part.start(), part.end(), part.lane(), part.outbound(), true, branch, offset));
            offset += part.path().length();
        }
        return true;
    }

    private static String name(UUID station, Map<UUID, GlobalStation> stations, Map<UUID, StationName> names) {
        var alias = names.get(station);
        if (alias != null) {
            return alias.key();
        }
        var known = stations.get(station);
        return known == null ? "" : known.name;
    }

    /** The stations a pattern visits on this route until it reaches one a second time, which is where it turns back. */
    private static List<String> outbound(RailServiceConfig.Pattern pattern, int first, String route, Map<UUID, GlobalStation> stations,
                                         Map<UUID, StationName> names) {
        var run = new ArrayList<String>();
        var listed = pattern.calls();
        // Read from the given turnback, whichever stop the list happens to start with.
        var calls = new ArrayList<RailServiceConfig.Call>(listed.subList(first, listed.size()));
        calls.addAll(listed.subList(0, first));
        for (int i = 0; i < calls.size(); i++) {
            var call = calls.get(i);
            boolean arrives = i > 0 && calls.get(i - 1).route().equals(route) || i == 0 && pattern.cyclic() && calls.getLast().route().equals(route);
            if (!call.route().equals(route) && !arrives) {
                continue;
            }
            String name = name(call.station(), stations, names);
            if (name.isEmpty()) {
                continue;
            }
            if (run.contains(name)) {
                break;
            }
            run.add(name);
            if (i > 0 && call.turnback()) {
                break;
            }
        }
        return run;
    }

    /** Adds the stations of one run to the column order, reversed when it runs the other way along the known stations. */
    private static void merge(List<String> columns, List<String> run) {
        int before = -1, after = -1;
        for (String name : run) {
            int index = columns.indexOf(name);
            if (index >= 0) {
                if (before < 0) {
                    before = index;
                } else if (after < 0) {
                    after = index;
                }
            }
        }
        var ordered = new ArrayList<>(run);
        if (before >= 0 && after >= 0 && after < before) {
            java.util.Collections.reverse(ordered);
        }
        int last = -1;
        for (String name : ordered) {
            int index = columns.indexOf(name);
            if (index >= 0) {
                last = index;
            } else {
                columns.add(last + 1, name);
                last++;
            }
        }
    }

    private static void leg(RailServiceConfig config, Map<String, RailSectionGraph.Path> paths, List<String> sections, int a, int b,
                            Map<String, Boolean> single, Map<String, Placement> placed, List<Placement> order, List<Join> links) {
        double length = 0;
        for (String key : sections) {
            var path = paths.get(key);
            length += path == null ? 0 : path.length();
        }
        if (length <= 0) {
            return;
        }
        boolean outbound = b > a;
        double offset = 0;
        Placement previous = null;
        for (String key : sections) {
            var path = paths.get(key);
            if (path == null) {
                previous = null;
                continue;
            }
            float start = (float) (a + (b - a) * offset / length), end = (float) (a + (b - a) * (offset + path.length()) / length);
            offset += path.length();
            var placement = placed.get(key);
            if (placement == null) {
                var section = config.sections().get(key);
                int lane = single.containsKey(key) ? DispatchDiagram.SINGLE
                    : section != null && section.role() == RailServiceConfig.Role.REFUGE
                        ? outbound ? DispatchDiagram.OUT_LOOP : DispatchDiagram.IN_LOOP
                        : outbound ? DispatchDiagram.OUT_MAIN : DispatchDiagram.IN_MAIN;
                // Both directions of a single track are the same rails: draw them once.
                boolean drawn = !single.containsKey(key) || single.get(key) || !placed.containsKey(pairOf(config, key));
                placement = new Placement(key, path, start, end, lane, outbound, drawn);
                placed.put(key, placement);
                order.add(placement);
            }
            if (previous != null) {
                transition(previous, placement, links);
            }
            previous = placement;
        }
    }

    private static void transition(Placement first, Placement second, List<Join> links) {
        if (first.lane() == second.lane() || Math.abs(first.end() - second.start()) > .01f) {
            return;
        }
        float at = first.end(), direction = Math.signum(second.end() - second.start());
        var link = side(second.lane()) && !side(first.lane())
            ? new DispatchDiagram.Link(at, first.lane(), at + direction * Math.min(TURNOUT, Math.abs(second.end() - second.start()) / 3),
                second.lane(), DispatchDiagram.FREE)
            : new DispatchDiagram.Link(at - direction * Math.min(TURNOUT, Math.abs(first.end() - first.start()) / 3), first.lane(),
                at, second.lane(), DispatchDiagram.FREE);
        links.add(new Join(first.key(), second.key(), link));
    }

    private static String pairOf(RailServiceConfig config, String key) {
        for (var pair : config.singleTracks().values()) {
            if (pair.forward().equals(key)) {
                return pair.reverse();
            }
            if (pair.reverse().equals(key)) {
                return pair.forward();
            }
        }
        return "";
    }

    private static boolean side(int lane) {
        return lane != DispatchDiagram.OUT_MAIN && lane != DispatchDiagram.IN_MAIN;
    }

    private static List<PlatformSite> platforms(RailServiceConfig config, List<String> columns, List<Placement> order,
                                                            Map<UUID, GlobalStation> stations, Map<UUID, StationName> names,
                                                            Map<String, Boolean> departures, Set<UUID> bayPlatforms) {
        var result = new ArrayList<PlatformSite>();
        var seen = new HashSet<String>();
        var ids = new HashSet<UUID>();
        config.patterns().values().forEach(pattern -> pattern.calls().forEach(call -> {
            ids.add(call.station());
            ids.addAll(call.platforms());
        }));
        for (UUID id : ids.stream().sorted().toList()) {
            var station = stations.get(id);
            if (station == null || station.edgeLocation == null) {
                continue;
            }
            String caption = name(id, stations, names);
            for (var placement : order) {
                for (var range : placement.path().ranges().values()) {
                    TrackEdge edge = range.edge();
                    var from = edge.node1.getLocation();
                    var to = edge.node2.getLocation();
                    if (!(station.edgeLocation.getFirst().equals(from) && station.edgeLocation.getSecond().equals(to)
                            || station.edgeLocation.getFirst().equals(to) && station.edgeLocation.getSecond().equals(from))) {
                        continue;
                    }
                    double t = placement.path().progress(new RailSectionGraph.Point(edge, station.getLocationOn(edge)));
                    var point = t < 0 ? null : placement.position(t);
                    if (point != null && seen.add(id + "/" + Math.round(point.lane()))) {
                        var platform = new DispatchDiagram.Platform(point.x() - PLATFORM, point.x() + PLATFORM, Math.round(point.lane()),
                            caption, bayPlatforms.contains(id));
                        // Schematic lanes have no geographical orientation.
                        result.add(new PlatformSite(platform, id, Vec3.ZERO));
                        seen.add(caption + "/" + Math.round(point.lane()));
                    }
                }
            }
        }
        // Platforms off the registered track stand at their station's column, beside the track of the next leg.
        for (int column = 0; column < columns.size(); column++) {
            String name = columns.get(column);
            for (boolean outbound : new boolean[] {true, false}) {
                if (!departures.containsKey(name + "/" + outbound)) {
                    continue;
                }
                int lane = outbound ? DispatchDiagram.OUT_MAIN : DispatchDiagram.IN_MAIN;
                boolean anyDrawn = result.stream().anyMatch(site -> site.platform().name().equals(name));
                if (!anyDrawn && seen.add(name + "/" + lane)) {
                    result.add(new PlatformSite(new DispatchDiagram.Platform(column - PLATFORM, column + PLATFORM, lane, name)));
                }
            }
        }
        // A terminus is only departed one way: its arriving track gets the platform too.
        for (int column = 0; column < columns.size(); column++) {
            String name = columns.get(column);
            if (result.stream().noneMatch(site -> site.platform().name().equals(name))) {
                result.add(new PlatformSite(new DispatchDiagram.Platform(column - PLATFORM, column + PLATFORM, DispatchDiagram.OUT_MAIN, name)));
            }
        }
        return result;
    }

    // ---- live state ----

    /** Block pieces along one section with their occupancy, and the signals that face its direction of travel. */
    private static void blocks(Placement placement, boolean physical, List<DispatchDiagram.Segment> segments, List<DispatchDiagram.Link> links,
                               Set<DispatchDiagram.Signal> signals) {
        var path = placement.path();
        var graph = path.graph();
        var ranges = path.ranges().values().stream().sorted(Comparator.comparingDouble(RailSectionGraph.Range::offset)).toList();
        UUID current = null;
        double pieceStart = 0;
        for (var range : ranges) {
            var edge = range.edge();
            var data = edge.getEdgeData();
            var boundaries = new ArrayList<SignalBoundary>();
            for (var point : data.getPoints()) {
                double at = point.getLocationOn(edge);
                if (point instanceof SignalBoundary boundary && at >= range.from() - 1e-5 && at <= range.to() + 1e-5) {
                    boundaries.add(boundary);
                }
            }
            boundaries.sort(Comparator.comparingDouble(boundary -> boundary.getLocationOn(edge)));
            UUID entering = boundaries.isEmpty() ? data.hasSignalBoundaries() ? null : data.getEffectiveEdgeGroupId(graph)
                : boundaries.getFirst().getGroup(edge.node1);
            if (entering == null) {
                entering = data.getGroupAtPosition(graph, range.from() + Math.min(.001, (range.to() - range.from()) / 2));
            }
            double start = progress(path, range, range.from());
            if (current == null) {
                current = entering;
                pieceStart = start;
            } else if (!current.equals(entering)) {
                piece(placement, pieceStart, start, current, segments, links);
                current = entering;
                pieceStart = start;
            }
            for (var boundary : boundaries) {
                double at = progress(path, range, Math.clamp(boundary.getLocationOn(edge), range.from(), range.to()));
                piece(placement, pieceStart, at, current, segments, links);
                current = boundary.getGroup(edge.node2);
                pieceStart = at;
                boolean side = boundary.isPrimary(edge.node2);
                var point = placement.position(at);
                boolean visible = !boundary.blockEntities.get(side).isEmpty();
                if (point != null && (visible || !boundary.blockEntities.get(!side).isEmpty()) && signals.size() < DispatchDiagram.MAX_SIGNALS) {
                    boolean opposite = !boundary.blockEntities.get(!side).isEmpty();
                    if (!physical || visible) {
                        signals.add(new DispatchDiagram.Signal(point.x(), point.lane(), placement.outbound(),
                            visible ? aspect(boundary, side) : DispatchDiagram.STOP, visible));
                    }
                    if (physical && opposite && signals.size() < DispatchDiagram.MAX_SIGNALS) {
                        signals.add(new DispatchDiagram.Signal(point.x(), point.lane(), !placement.outbound(), aspect(boundary, !side)));
                    }
                }
            }
        }
        piece(placement, pieceStart, 1, current, segments, links);
    }

    /**
     * Finds track that leaves one drawn lane and reaches another without being part of any drawn section, and draws it as a
     * diagonal between the two lanes. Plain track in between (no further switches) is followed up to {@link #CROSSOVER_REACH}.
     */
    static List<Crossover> crossovers(List<Placement> placements) {
        var nodes = new HashMap<com.simibubi.create.content.trains.graph.TrackNode, List<OnTrack>>();
        var used = new HashSet<Set<com.simibubi.create.content.trains.graph.TrackNode>>();
        com.simibubi.create.content.trains.graph.TrackGraph graph = null;
        for (var placement : placements) {
            var path = placement.path();
            if (path == null || path.length() <= 0) {
                continue;
            }
            graph = graph == null ? path.graph() : graph;
            for (var range : path.ranges().values()) {
                var edge = range.edge();
                used.add(Set.of(edge.node1, edge.node2));
                if (!placement.drawn() || path.graph() != graph) {
                    continue;
                }
                if (range.from() < 1e-3) {
                    nodes.computeIfAbsent(edge.node1, unused -> new ArrayList<>()).add(new OnTrack(placement, progress(path, range, 0)));
                }
                if (range.to() > edge.getLength() - 1e-3) {
                    nodes.computeIfAbsent(edge.node2, unused -> new ArrayList<>())
                        .add(new OnTrack(placement, progress(path, range, edge.getLength())));
                }
            }
        }
        var result = new ArrayList<Crossover>();
        var seen = new HashSet<Set<com.simibubi.create.content.trains.graph.TrackNode>>();
        for (var start : nodes.entrySet()) {
            for (var first : graph.getConnectionsFrom(start.getKey()).entrySet()) {
                if (used.contains(Set.of(start.getKey(), first.getKey()))) {
                    continue;
                }
                var previous = start.getKey();
                var current = first.getKey();
                var edge = first.getValue();
                double length = edge.getLength();
                while (!nodes.containsKey(current) && length <= CROSSOVER_REACH) {
                    var onward = graph.getConnectionsFrom(current);
                    if (onward.size() != 2) {
                        break;
                    }
                    var from = previous;
                    var next = onward.entrySet().stream().filter(entry -> entry.getKey() != from).findFirst().orElse(null);
                    if (next == null || used.contains(Set.of(current, next.getKey()))) {
                        break;
                    }
                    previous = current;
                    current = next.getKey();
                    length += next.getValue().getLength();
                }
                var ends = nodes.get(current);
                if (ends == null || length > CROSSOVER_REACH || !seen.add(Set.of(start.getKey(), current))) {
                    continue;
                }
                Crossover found = null;
                for (var a : start.getValue()) {
                    for (var b : ends) {
                        var from = a.placement().position(a.progress());
                        var to = b.placement().position(b.progress());
                        if (from != null && to != null && from.lane() != to.lane()) {
                            found = new Crossover(from, to, edge);
                        }
                    }
                }
                if (found != null) {
                    result.add(found);
                }
            }
        }
        return List.copyOf(result);
    }

    private static double progress(RailSectionGraph.Path path, RailSectionGraph.Range range, double position) {
        return Math.clamp((range.offset() + position - range.from()) / path.length(), 0, 1);
    }

    private static void piece(Placement placement, double from, double to, UUID group, List<DispatchDiagram.Segment> segments,
                              List<DispatchDiagram.Link> links) {
        if (!placement.drawn() || to - from < 1e-4) {
            return;
        }
        var data = group == null ? null : Create.RAILWAYS.signalEdgeGroups.get(group);
        UUID block = data == null || data.fallbackGroup ? null : group;
        int state = state(group);
        if (placement.branch() == null) {
            piece(placement.position(from), placement.position(to), state, block, segments, links);
            return;
        }
        var branch = placement.branch();
        double start = placement.offset() + from * placement.path().length();
        double end = placement.offset() + to * placement.path().length();
        for (int i = 1; i < branch.knots().size(); i++) {
            double a = Math.max(start, branch.knots().get(i - 1).distance());
            double b = Math.min(end, branch.knots().get(i).distance());
            if (b > a + 1e-4) {
                piece(branch.position(a), branch.position(b), state, block, segments, links);
            }
        }
    }

    private static void piece(Position a, Position b, int state, UUID block, List<DispatchDiagram.Segment> segments, List<DispatchDiagram.Link> links) {
        if (a.equals(b)) {
            return;
        }
        if (a.lane() == b.lane() && a.lane() == (int) a.lane()) {
            if (segments.size() < DispatchDiagram.MAX_SEGMENTS) {
                segments.add(new DispatchDiagram.Segment(Math.min(a.x(), b.x()), Math.max(a.x(), b.x()), (int) a.lane(), state, block));
            }
        } else if (links.size() < DispatchDiagram.MAX_LINKS) {
            links.add(new DispatchDiagram.Link(a.x(), a.lane(), b.x(), b.lane(), state, block));
        }
    }

    private static int state(UUID id) {
        if (LineDispatch.blockClosed(id)) {
            return DispatchDiagram.CLOSED;
        }
        var group = id == null ? null : Create.RAILWAYS.signalEdgeGroups.get(id);
        if (group == null) {
            return DispatchDiagram.UNKNOWN;
        }
        if (!group.trains.isEmpty()) {
            return DispatchDiagram.OCCUPIED;
        }
        return group.reserved != null ? DispatchDiagram.RESERVED : DispatchDiagram.FREE;
    }

    private static int aspect(SignalBoundary boundary, boolean side) {
        return switch (boundary.cachedStates.get(side)) {
            case GREEN -> DispatchDiagram.PROCEED;
            case YELLOW -> DispatchDiagram.CAUTION;
            case RED, INVALID -> DispatchDiagram.STOP;
        };
    }

    private static DispatchDiagram.Mark mark(Geometry geometry, int index, Where where, Map<UUID, GlobalStation> stations,
                                             Map<UUID, StationName> names) {
        if (where == null) {
            return null;
        }
        if (where.head() != null) {
            Position reversePosition = null;
            boolean reverseOutbound = false;
            var edge = where.head().edge();
            for (var placement : geometry.placements()) {
                double t = placement.path().progress(where.head());
                var point = t < 0 ? null : placement.position(t);
                if (point != null) {
                    return new DispatchDiagram.Mark(index, point.x(), point.lane(), placement.outbound());
                }
                if (reversePosition == null && (geometry.physical() != null || branchPlacement(placement))) {
                    var opposite = placement.path().graph().getConnectionsFrom(edge.node2).get(edge.node1);
                    if (opposite != null) {
                        double back = placement.path().progress(new RailSectionGraph.Point(opposite, edge.getLength() - where.head().distance()));
                        if (back >= 0) {
                            reversePosition = placement.position(back);
                            reverseOutbound = !placement.outbound();
                        }
                    }
                }
            }
            if (reversePosition != null) {
                return new DispatchDiagram.Mark(index, reversePosition.x(), reversePosition.lane(), reverseOutbound);
            }
        }
        String station = where.station() == null ? "" : name(where.station(), stations, names);
        if (station.isEmpty()) {
            return null;
        }
        boolean outbound = where.outbound() == null || where.outbound();
        if (geometry.physical() != null) {
            var position = geometry.physical().stops().get(where.station());
            return position == null ? null : new DispatchDiagram.Mark(index, position.x(), position.lane(), outbound);
        }
        DispatchDiagram.Platform best = null;
        boolean bay = geometry.topology().turnbacks().stream().anyMatch(track -> track.platform().equals(where.station()));
        for (var site : geometry.platforms()) {
            var platform = site.platform();
            if (!platform.name().equals(station)) {
                continue;
            }
            if (bay && platform.reversal()) {
                best = platform;
                break;
            }
            if (best == null || outbound(platform.lane()) == outbound) {
                best = platform;
            }
        }
        return best == null ? null : new DispatchDiagram.Mark(index, (best.x0() + best.x1()) / 2, best.lane(), outbound);
    }

    private static boolean outbound(float lane) {
        return lane <= DispatchDiagram.SINGLE;
    }

    static synchronized void clear() {
        cache.clear();
    }
}
