package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;
import com.simibubi.create.content.trains.station.GlobalStation;

/** Station-side metering for bidirectional track. Create remains responsible for signals and collisions. */
final class SingleTrackDispatch {
    enum State {
        NONE(""), SINGLE("single_track"), WAIT("single_wait"), SIGNAL("single_red"), CHECK("single_check");

        final String label;
        State(String label) { this.label = label; }
    }

    record Direction(UUID group, SignalBoundary entry, boolean primary) { }
    private record Signal(SignalBoundary boundary, boolean primary) { }
    private record Passage(Set<UUID> groups, List<Signal> signals) { }
    record Plan(Set<String> sections, Map<String, Direction> directions, Set<String> resolved, Map<UUID, UUID> platforms,
                Map<String, Passage> passages, Set<UUID> groups) { }
    private record Traffic(Set<UUID> trains, Set<UUID> inside, boolean reserved) {
        boolean clearFor(UUID train) {
            return (!reserved || trains.contains(train)) && trains.stream().allMatch(train::equals);
        }
    }
    private record Request(Set<UUID> groups, long since, long tick) { }
    private record Grant(Schedule schedule, UUID departure, Set<UUID> groups, long active) { }

    private static final double MARGIN = .001;
    private static final int INACTIVE_TICKS = 600;
    private static final Plan EMPTY = new Plan(Set.of(), Map.of(), Set.of(), Map.of(), Map.of(), Set.of());
    private Plan plan = EMPTY;
    private Map<UUID, Traffic> traffic = Map.of();
    private Set<String> red = Set.of();
    private final Map<UUID, Request> queue = new HashMap<>();
    private final Map<UUID, Grant> grants = new HashMap<>();
    private final Map<UUID, State> reasons = new HashMap<>();

    static Plan resolve(RailServiceConfig config, Map<String, RailSectionGraph.Path> paths, Map<UUID, GlobalStation> stations) {
        if (config.singleTracks().isEmpty()) {
            return EMPTY;
        }
        var directions = new HashMap<String, Direction>();
        var sections = new HashSet<String>();
        var resolved = new HashSet<String>();
        var shared = new HashMap<UUID, List<String>>();
        config.singleTracks().forEach((key, pair) -> {
            sections.add(pair.forward());
            sections.add(pair.reverse());
            var forward = paths.get(pair.forward());
            var reverse = paths.get(pair.reverse());
            if (!RailSectionGraph.opposite(forward, reverse)) {
                return;
            }
            var f = direction(forward);
            var r = direction(reverse);
            if (f != null && r != null && f.group().equals(r.group())) {
                directions.put(pair.forward(), f);
                directions.put(pair.reverse(), r);
                shared.computeIfAbsent(f.group(), ignored -> new ArrayList<>()).add(key);
                resolved.add(key);
            }
        });
        shared.values().stream().filter(keys -> keys.size() > 1).flatMap(List::stream).forEach(key -> {
            resolved.remove(key);
            directions.remove(config.singleTracks().get(key).forward());
            directions.remove(config.singleTracks().get(key).reverse());
        });
        var platforms = new HashMap<UUID, UUID>();
        if (!stations.isEmpty()) {
            var stationIds = new HashSet<UUID>();
            config.patterns().values().forEach(pattern -> pattern.calls().forEach(call -> {
                stationIds.add(call.station());
                stationIds.addAll(call.platforms());
            }));
            // Resolve only scheduled stations in graphs with a configured single-track movement.
            var graphs = new HashSet<TrackGraph>();
            directions.keySet().forEach(key -> graphs.add(paths.get(key).graph()));
            for (var graph : graphs) {
                for (UUID id : stationIds) {
                    var station = graph.getPoint(EdgePointType.STATION, id);
                    if (station == null || station.edgeLocation == null) {
                        continue;
                    }
                    var start = graph.locateNode(station.edgeLocation.getFirst());
                    var end = graph.locateNode(station.edgeLocation.getSecond());
                    var edge = start == null || end == null ? null : graph.getConnectionsFrom(start).get(end);
                    if (edge != null) {
                        UUID group = edge.getEdgeData().getGroupAtPosition(graph, station.getLocationOn(edge));
                        if (normalGroup(group)) {
                            platforms.put(id, group);
                        }
                    }
                }
            }
        }
        var passages = new HashMap<String, Passage>();
        var groups = new HashSet<>(platforms.values());
        var legs = new HashSet<String>();
        config.patterns().values().forEach(pattern -> pattern.calls().stream()
            .filter(call -> call.sections().stream().anyMatch(sections::contains)).forEach(call -> legs.addAll(call.sections())));
        for (String section : legs) {
            var path = paths.get(section);
            if (path != null) {
                var passage = passage(path);
                passages.put(section, passage);
                groups.addAll(passage.groups());
            }
        }
        directions.values().forEach(direction -> groups.add(direction.group()));
        return new Plan(Set.copyOf(sections), Map.copyOf(directions), Set.copyOf(resolved), Map.copyOf(platforms),
            Map.copyOf(passages), Set.copyOf(groups));
    }

    static Plan authored(Map<String, RailSectionGraph.Path> sections, Map<UUID, GlobalStation> stations) {
        var directions = new HashMap<String, Direction>();
        var passages = new HashMap<String, Passage>();
        var groups = new HashSet<UUID>();
        var platforms = new HashMap<UUID, UUID>();
        for (var section : sections.entrySet()) {
            var path = section.getValue();
            if (path == null) {
                continue;
            }
            var passage = passage(path);
            if (!passage.groups().isEmpty()) {
                passages.put(section.getKey(), passage);
                var group = passage.groups().stream().min(UUID::compareTo).orElseThrow();
                directions.put(section.getKey(), new Direction(group, null, false));
                groups.addAll(passage.groups());
            }
        }
        var graphs = sections.values().stream().filter(Objects::nonNull).map(RailSectionGraph.Path::graph).distinct().toList();
        // Only the platforms the authored services call at; other stations' blocks are not read every tick.
        for (var graph : graphs) {
            for (UUID id : stations.keySet()) {
                var station = graph.getPoint(EdgePointType.STATION, id);
                if (station == null || station.edgeLocation == null) {
                    continue;
                }
                var a = graph.locateNode(station.edgeLocation.getFirst());
                var b = graph.locateNode(station.edgeLocation.getSecond());
                var edge = a == null || b == null ? null : graph.getConnectionsFrom(a).get(b);
                if (edge == null) {
                    continue;
                }
                var group = edge.getEdgeData().getGroupAtPosition(graph, station.getLocationOn(edge));
                if (normalGroup(group)) {
                    platforms.put(station.id, group);
                    groups.add(group);
                }
            }
        }
        return new Plan(Set.copyOf(sections.keySet()), Map.copyOf(directions), Set.of(), Map.copyOf(platforms), Map.copyOf(passages), Set.copyOf(groups));
    }

    static Plan combined(Plan legacy, Plan authored) {
        if (legacy.sections().isEmpty()) {
            return authored;
        }
        if (authored.sections().isEmpty()) {
            return legacy;
        }
        var sections = new HashSet<>(legacy.sections());
        var directions = new HashMap<>(legacy.directions());
        var platforms = new HashMap<>(legacy.platforms());
        var passages = new HashMap<>(legacy.passages());
        var groups = new HashSet<>(legacy.groups());
        sections.addAll(authored.sections());
        directions.putAll(authored.directions());
        platforms.putAll(authored.platforms());
        passages.putAll(authored.passages());
        groups.addAll(authored.groups());
        return new Plan(Set.copyOf(sections), Map.copyOf(directions), legacy.resolved(), Map.copyOf(platforms), Map.copyOf(passages), Set.copyOf(groups));
    }

    /** Read both the single line and the intervening approach and switch blocks on the same scheduled leg. */
    private static Passage passage(RailSectionGraph.Path path) {
        var groups = new HashSet<UUID>();
        var signals = new ArrayList<Signal>();
        for (var range : path.ranges().values()) {
            var edge = range.edge();
            var data = edge.getEdgeData();
            UUID start = data.getGroupAtPosition(path.graph(), range.from() + Math.min(MARGIN, (range.to() - range.from()) / 2));
            if (normalGroup(start)) {
                groups.add(start);
            }
            for (var point : data.getPoints()) {
                double position = point.getLocationOn(edge);
                if (point instanceof SignalBoundary boundary && position >= range.from() - MARGIN && position < range.to() - MARGIN) {
                    UUID entering = boundary.getGroup(edge.node2);
                    if (normalGroup(entering)) {
                        groups.add(entering);
                    }
                    signals.add(new Signal(boundary, boundary.isPrimary(edge.node2)));
                }
            }
        }
        return new Passage(Set.copyOf(groups), List.copyOf(signals));
    }

    private static Direction direction(RailSectionGraph.Path path) {
        UUID group = null;
        for (var range : path.ranges().values()) {
            var edge = range.edge();
            var data = edge.getEdgeData();
            UUID inside = data.getGroupAtPosition(path.graph(), range.from() + (range.to() - range.from()) / 2);
            if (!normalGroup(inside) || group != null && !group.equals(inside)) {
                return null;
            }
            for (var point : data.getPoints()) {
                if (point instanceof SignalBoundary boundary && point.getLocationOn(edge) > range.from() + MARGIN
                        && point.getLocationOn(edge) < range.to() - MARGIN
                        && (!inside.equals(boundary.getGroup(edge.node1)) || !inside.equals(boundary.getGroup(edge.node2)))) {
                    return null;
                }
            }
            group = inside;
        }
        var entry = path.entry();
        SignalBoundary entrance = null;
        for (var point : entry.edge().getEdgeData().getPoints()) {
            if (point instanceof SignalBoundary boundary && point.getLocationOn(entry.edge()) <= entry.distance() + MARGIN
                    && group.equals(boundary.getGroup(entry.edge().node2)) && !group.equals(boundary.getGroup(entry.edge().node1))) {
                entrance = boundary;
            }
        }
        return new Direction(group, entrance, entrance != null && entrance.isPrimary(entry.edge().node2));
    }

    static boolean normalGroup(UUID id) {
        var group = id == null ? null : Create.RAILWAYS.signalEdgeGroups.get(id);
        return group != null && !group.fallbackGroup;
    }

    synchronized void clear() {
        plan = EMPTY;
        traffic = Map.of();
        red = Set.of();
        queue.clear();
        grants.clear();
        reasons.clear();
    }

    /** Copy native signal state on the server thread, even when a mod ticks trains asynchronously. */
    synchronized boolean refresh(Plan next, long tick) {
        if (next.sections().isEmpty()) {
            if (plan != EMPTY) {
                clear();
            }
            return true;
        }
        var seen = new HashMap<UUID, Traffic>();
        var forced = new HashSet<String>();
        try {
            for (UUID id : next.groups()) {
                var group = Create.RAILWAYS.signalEdgeGroups.get(id);
                if (group == null || group.fallbackGroup) {
                    continue;
                }
                seen.put(id, readTraffic(group));
            }
            next.directions().forEach((key, direction) -> {
                if (direction.entry() != null && direction.entry().isForcedRed(direction.primary())) {
                    forced.add(key);
                }
            });
            next.passages().forEach((key, passage) -> {
                if (passage.signals().stream().anyMatch(signal -> signal.boundary().isForcedRed(signal.primary()))) {
                    forced.add(key);
                }
            });
        } catch (ConcurrentModificationException ignored) {
            // Threaded trains can change native occupancy while the server copies it.
            return false;
        }
        plan = next;
        traffic = Map.copyOf(seen);
        red = Set.copyOf(forced);
        queue.entrySet().removeIf(entry -> tick - entry.getValue().tick() > 10);
        reasons.keySet().retainAll(queue.keySet());
        grants.replaceAll((id, grant) -> {
            Train train = Create.RAILWAYS.trains.get(id);
            if (train == null || train.runtime.schedule != grant.schedule() || train.runtime.paused || train.manualTick || train.derailed
                    || train.currentStation != null && !train.currentStation.equals(grant.departure())
                    || train.navigation.destination == null && train.currentStation == null) {
                return new Grant(grant.schedule(), grant.departure(), Set.of(), tick);
            }
            var remaining = new HashSet<>(grant.groups());
            remaining.removeIf(group -> !traffic.containsKey(group) || traffic.get(group).inside().contains(id));
            long active = train.navigation.destination != null && Math.abs(train.speed) > .0001 ? tick : grant.active();
            return new Grant(grant.schedule(), grant.departure(), tick - active > INACTIVE_TICKS ? Set.of() : Set.copyOf(remaining), active);
        });
        grants.values().removeIf(grant -> grant.groups().isEmpty());
        return true;
    }

    private static Traffic readTraffic(SignalEdgeGroup root) {
        var trains = new HashSet<UUID>();
        var inside = new HashSet<UUID>();
        var seen = new HashSet<UUID>();
        var pending = new ArrayDeque<UUID>();
        boolean reserved = false;
        pending.add(root.id);
        while (!pending.isEmpty()) {
            UUID id = pending.removeFirst();
            if (!seen.add(id)) {
                continue;
            }
            var group = Create.RAILWAYS.signalEdgeGroups.get(id);
            if (group == null) {
                continue;
            }
            reserved |= group.reserved != null;
            group.trains.forEach(train -> {
                trains.add(train.id);
                if (id.equals(root.id) && train.occupiedSignalBlocks.containsKey(id)) {
                    inside.add(train.id);
                }
            });
            pending.addAll(group.intersecting.values());
        }
        return new Traffic(Set.copyOf(trains), Set.copyOf(inside), reserved);
    }

    synchronized boolean applies(List<String> sections) {
        return sections.stream().anyMatch(plan.sections()::contains);
    }

    synchronized State status(UUID train, List<String> sections) {
        if (sections.stream().anyMatch(key -> plan.sections().contains(key) && !plan.directions().containsKey(key))) {
            return State.CHECK;
        }
        return reasons.getOrDefault(train, applies(sections) ? State.SINGLE : State.NONE);
    }

    /** The entry check runs before Create starts a destination instruction, at a platform. */
    synchronized boolean hold(Train train, List<String> sections, RailServiceConfig.Call stop, boolean connected, long tick) {
        var groups = new HashSet<UUID>();
        State state = State.SINGLE;
        for (String key : sections) {
            if (!plan.sections().contains(key)) {
                continue;
            }
            var direction = plan.directions().get(key);
            if (!connected || direction == null || !traffic.containsKey(direction.group())) {
                state = State.CHECK;
                continue;
            }
            groups.add(direction.group());
            if (red.contains(key) && state != State.CHECK) {
                state = State.SIGNAL;
            }
        }
        if (groups.isEmpty() && state == State.SINGLE) {
            return false;
        }
        for (String key : sections) {
            var passage = plan.passages().get(key);
            if (passage != null) {
                groups.addAll(passage.groups());
                if (red.contains(key) && state != State.CHECK) {
                    state = State.SIGNAL;
                }
            }
        }
        // A receiving platform has another independent block. Where alternative platforms span
        // several blocks, Create chooses the actual path and checks its signals instead.
        if (stop != null) {
            UUID platform = plan.platforms().get(stop.station());
            if (platform != null && traffic.containsKey(platform)
                    && stop.platforms().stream().allMatch(alt -> Objects.equals(platform, plan.platforms().get(alt)))) {
                groups.add(platform);
            }
        }
        var previous = queue.get(train.id);
        var request = new Request(Set.copyOf(groups), previous == null || !previous.groups().equals(groups) ? tick : previous.since(), tick);
        if (state == State.SINGLE && (!available(train.id, groups) || queue.entrySet().stream().anyMatch(entry -> {
            UUID other = entry.getKey();
            Request earlier = entry.getValue();
            return !other.equals(train.id) && (earlier.since() < request.since()
                    || earlier.since() == request.since() && other.compareTo(train.id) < 0)
                && earlier.groups().stream().anyMatch(groups::contains) && available(other, earlier.groups())
                && reasons.get(other) == State.WAIT;
        }))) {
            state = State.WAIT;
        }
        if (state != State.SINGLE) {
            queue.put(train.id, request);
            reasons.put(train.id, state);
            return true;
        }
        var existing = grants.get(train.id);
        if (existing == null || existing.schedule() != train.runtime.schedule || !Objects.equals(existing.departure(), train.currentStation)) {
            grants.put(train.id, new Grant(train.runtime.schedule, train.currentStation, request.groups(), tick));
        }
        queue.remove(train.id);
        reasons.remove(train.id);
        return false;
    }

    private boolean available(UUID train, Set<UUID> groups) {
        return groups.stream().allMatch(group -> traffic.get(group) != null && traffic.get(group).clearFor(train))
            && grants.entrySet().stream().noneMatch(entry -> !entry.getKey().equals(train) && entry.getValue().groups().stream().anyMatch(groups::contains));
    }
}
