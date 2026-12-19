package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;
import com.simibubi.create.content.trains.station.GlobalStation;

/** Platform permissions are per physical Create station and per dispatch line. */
final class DispatchPlatforms {
    static final int PASS_ONLY = net.createtraincontrol.train.dispatch.DispatchPlanPayload.PASS_ONLY;
    private record Choice(UUID station, int rank) { }
    private record Rules(Map<DispatchTracks.Key, Map<String, List<Choice>>> groups,
                         Map<DispatchTracks.Key, Map<String, List<UUID>>> passOnly) { }
    private record Connection(DispatchTracks.Key key, long revision, TrackGraph graph, UUID from, UUID to, String dimension, boolean reverse) { }
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final Map<UUID, Long> warned = new ConcurrentHashMap<>();
    private static volatile Rules rules = new Rules(Map.of(), Map.of());
    private static volatile Map<Connection, Boolean> connections = new ConcurrentHashMap<>();
    private static long connectionsAt = Long.MIN_VALUE;

    private DispatchPlatforms() { }

    static void clear() {
        rules = new Rules(Map.of(), Map.of());
        connections = new ConcurrentHashMap<>();
        connectionsAt = Long.MIN_VALUE;
    }

    static void publish(Map<DispatchTracks.Key, Map<UUID, Integer>> configured, DispatchData dispatch) {
        long tick = DispatchTracks.gameTick();
        if (connectionsAt == Long.MIN_VALUE || tick < connectionsAt || tick - connectionsAt >= 20) {
            // Departure holds are checked every tick. Reuse the structural path for up to a second.
            connections = new ConcurrentHashMap<>();
            connectionsAt = tick;
        }
        var groups = new HashMap<DispatchTracks.Key, Map<String, List<Choice>>>();
        var passOnly = new HashMap<DispatchTracks.Key, Map<String, List<UUID>>>();
        configured.forEach((key, stations) -> {
            var line = dispatch.controller(key.route());
            if (line == null || !key.route().equals(line.route) || stations.isEmpty()) {
                return;
            }
            var grouped = new HashMap<String, List<Choice>>();
            var through = new HashMap<String, List<UUID>>();
            stations.forEach((station, rank) -> {
                String group = DispatchTracks.stationGroup(station);
                if (rank == PASS_ONLY) {
                    through.computeIfAbsent(group, ignored -> new ArrayList<>()).add(station);
                } else {
                    grouped.computeIfAbsent(group, ignored -> new ArrayList<>()).add(new Choice(station, rank));
                }
            });
            grouped.replaceAll((station, choices) -> List.copyOf(choices));
            groups.put(key, Map.copyOf(grouped));
            through.replaceAll((station, choices) -> choices.stream().sorted().toList());
            passOnly.put(key, Map.copyOf(through));
        });
        rules = new Rules(Map.copyOf(groups), Map.copyOf(passOnly));
    }

    static boolean controlled(DispatchTracks.Key key, UUID station) {
        var current = rules;
        return !passOnly(current, key, station).isEmpty()
            || current.groups().getOrDefault(key, Map.of()).containsKey(DispatchTracks.stationGroup(station))
            || !DispatchTracks.endpointPlatforms(key, station).isEmpty();
    }

    private static List<Choice> choices(DispatchTracks.Key key, UUID station) {
        var current = rules;
        var choices = current.groups().getOrDefault(key, Map.of()).get(DispatchTracks.stationGroup(station));
        var endpoints = DispatchTracks.endpointPlatforms(key, station);
        if (choices != null) {
            return endpoints.isEmpty() ? choices : choices.stream().filter(choice -> endpoints.contains(choice.station())).toList();
        }
        var restricted = passOnly(current, key, station);
        var candidates = endpoints.isEmpty() ? List.of(station) : endpoints;
        return candidates.stream().filter(id -> !restricted.contains(id)).map(id -> new Choice(id, 1)).toList();
    }

    static int rank(DispatchTracks.Key key, UUID station) {
        return choices(key, station).stream().filter(choice -> choice.station().equals(station)).mapToInt(Choice::rank).findFirst().orElse(0);
    }

    static List<GlobalStation> platforms(Train train, DispatchTracks.Key key, UUID station, int rank) {
        return choices(key, station).stream().filter(choice -> rank == 0 || choice.rank() == rank)
            .sorted(Comparator.comparingInt(Choice::rank).thenComparing(choice -> !choice.station().equals(station)).thenComparing(Choice::station))
            .map(choice -> train.graph.getPoint(EdgePointType.STATION, choice.station())).filter(java.util.Objects::nonNull).toList();
    }

    private static List<UUID> passOnly(Rules current, DispatchTracks.Key key, UUID station) {
        return current.passOnly().getOrDefault(key, Map.of()).getOrDefault(DispatchTracks.stationGroup(station), List.of());
    }

    static List<GlobalStation> overtakingTracks(Train train, DispatchTracks.Key key, UUID station, boolean terminal) {
        var stops = platforms(train, key, station, 0);
        var bypass = passOnly(rules, key, station);
        if (terminal || bypass.isEmpty()) {
            return stops;
        }
        var result = new ArrayList<>(stops);
        for (UUID id : bypass) {
            var point = train.graph.getPoint(EdgePointType.STATION, id);
            if (point != null) {
                result.add(point);
            }
        }
        return result;
    }

    static List<GlobalStation> refuges(Train train, DispatchTracks.Key key, UUID station) {
        var alternatives = platforms(train, key, station, 2);
        var bypass = passOnly(rules, key, station);
        if (bypass.isEmpty()) {
            return alternatives;
        }
        var result = new ArrayList<>(alternatives);
        for (var stop : platforms(train, key, station, 1)) {
            if (bypass.stream().map(id -> train.graph.getPoint(EdgePointType.STATION, id))
                    .anyMatch(other -> other != null && independent(train, stop, other))) {
                result.add(stop);
            }
        }
        return result;
    }

    /**
     * The platforms a train may stand on to let a higher train pass: the refuge platforms first, then the spare ones. A spare
     * platform is only used once every refuge is taken, so the train does not stop on the main track in the express's way.
     */
    static List<GlobalStation> shelters(Train train, DispatchTracks.Key key, UUID station) {
        var result = new ArrayList<>(refuges(train, key, station));
        platforms(train, key, station, 3).stream().filter(spare -> !result.contains(spare)).forEach(result::add);
        return result;
    }

    static boolean available(Train train, GlobalStation station) {
        return available(train, station, false);
    }

    /**
     * Create counts a block as occupied while any signal reserves it, also for the train that made the reservation. A train
     * that chose this platform earlier (<code>chosen</code>) and is routed again keeps it: the reservation it left is its own.
     */
    static boolean available(Train train, GlobalStation station, boolean chosen) {
        var other = station.getNearestTrain();
        if (other != null && other != train && (station.id.equals(other.currentStation) || other.navigation.destination == station)) {
            return false;
        }
        var block = block(train, station);
        var group = block == null ? null : Create.RAILWAYS.signalEdgeGroups.get(block);
        return group == null || group.fallbackGroup || !group.isOccupiedUnless(train) || reservedByOwn(train, group, chosen);
    }

    private static boolean reservedByOwn(Train train, SignalEdgeGroup group, boolean chosen) {
        return group.reserved != null && (chosen || train.reservedSignalBlocks.contains(group.id)) && group.intersecting.isEmpty()
            && group.trains.stream().allMatch(inside -> inside == train);
    }

    /** Only forecast a busy berth free when every observed occupant is already leaving it. */
    static boolean availableBy(Train train, GlobalStation station, long ticks) {
        if (available(train, station)) {
            return true;
        }
        var approaching = station.getNearestTrain();
        if (approaching != null && approaching != train && approaching.navigation.destination == station) {
            return false;
        }
        UUID id = block(train, station);
        var group = id == null ? null : Create.RAILWAYS.signalEdgeGroups.get(id);
        if (group == null || group.fallbackGroup || group.trains.isEmpty() || group.reserved != null
                || LineDispatch.blockClosed(id, train) || !group.intersecting.isEmpty()) {
            return false;
        }
        return group.trains.stream().allMatch(other -> {
            if (other == train) {
                return true;
            }
            var destination = other.navigation.destination;
            double distance = other.navigation.distanceToDestination;
            if (other.graph != train.graph || destination == null || other.navigation.waitingForSignal != null
                    || other.carriageWaitingForChunks >= 0 || other.runtime.paused || !Double.isFinite(distance)
                    || Math.abs(other.speed) < .05) {
                return false;
            }
            UUID destinationBlock = block(other, destination);
            if (destinationBlock == null || id.equals(destinationBlock)) {
                return false;
            }
            return 2 * (distance + other.getTotalLength()) / Math.abs(other.speed) + 100 < ticks;
        });
    }

    private static UUID block(Train train, GlobalStation station) {
        var point = DispatchTracks.points(train.graph, station).stream().findFirst().orElse(null);
        return point == null ? null : point.edge().getEdgeData().getGroupAtPosition(train.graph, point.distance());
    }

    static boolean independent(Train train, GlobalStation a, GlobalStation b) {
        UUID first = block(train, a);
        UUID second = block(train, b);
        var firstGroup = first == null ? null : Create.RAILWAYS.signalEdgeGroups.get(first);
        var secondGroup = second == null ? null : Create.RAILWAYS.signalEdgeGroups.get(second);
        return firstGroup != null && secondGroup != null && !firstGroup.fallbackGroup && !secondGroup.fallbackGroup && !first.equals(second)
            && !firstGroup.intersecting.containsValue(second) && !secondGroup.intersecting.containsValue(first);
    }

    static int order(int rank, boolean yield) {
        if (yield && rank <= 2) {
            return 3 - rank;
        }
        if (yield) {
            return 0; // a spare platform chosen as the refuge
        }
        return rank;
    }

    static boolean connectedFrom(Train train, GlobalStation from, DispatchTracks.Key key, UUID onward,
                                 String dimension, boolean reverse) {
        return choices(key, onward).stream()
            .anyMatch(choice -> {
                var connection = new Connection(key, DispatchTracks.layoutRevision(), train.graph, from.id, choice.station(), dimension, reverse);
                return connections.computeIfAbsent(connection, ignored ->
                    DispatchTracks.forecastPaths(key, connection.graph(), from.id, connection.to(), dimension).stream()
                        .anyMatch(path -> !reverse || DispatchTracks.Departure.REVERSE.allows(from, path)));
            });
    }

    /** An empty choice happens when the platform rules and the registered track ends share no platform. Say so once a minute. */
    private static void warnNoPlatform(Train train, UUID expected) {
        long now = System.currentTimeMillis();
        var last = warned.put(train.id, now);
        if (last == null || now - last > 60_000) {
            LOGGER.warn("Dispatch: train {} has no usable platform at station {}; the platform settings and the registered track ends share none",
                train.id, expected);
        }
    }

    static DiscoveredPath select(Train train, DispatchTracks.Key key, UUID origin, UUID expected, DispatchTracks.Key onwardKey,
                                 UUID onward, String dimension, DispatchTracks.Departure direction, boolean reverseThere, UUID refuge,
                                 UUID previous) {
        var ranked = choices(key, expected).stream()
            .sorted(Comparator.comparing((Choice choice) -> refuge != null || !choice.station().equals(previous))
                .thenComparingInt((Choice choice) -> order(choice.rank(), choice.station().equals(refuge)))
                .thenComparing(choice -> !choice.station().equals(refuge))
                .thenComparing(choice -> !choice.station().equals(expected)).thenComparing(Choice::station)).toList();
        if (ranked.isEmpty()) {
            warnNoPlatform(train, expected);
        }
        for (var choice : ranked) {
            var target = train.graph.getPoint(EdgePointType.STATION, choice.station());
            if (target == null || !available(train, target, target.id.equals(previous))) {
                continue;
            }
            if ((!target.id.equals(expected) || controlled(onwardKey, onward))
                    && !connectedFrom(train, target, onwardKey, onward, dimension, reverseThere)) {
                continue;
            }
            if (choice.station().equals(refuge) && overtakingTracks(train, key, expected, false).stream()
                    .noneMatch(main -> independent(train, target, main))) {
                continue;
            }
            var path = DispatchTracks.platformPath(key, train, origin, target, dimension, direction);
            if (path != null) {
                return path;
            }
        }
        return null;
    }
}
