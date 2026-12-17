package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.station.GlobalStation;
import de.mrjulsen.crn.api.core.RailwayBackendApi;
import net.createmod.catnip.data.Couple;
import net.createtraincontrol.lcd.train.StationDoors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

final class DispatchTracks {
    static final int MAX_SECTIONS = 96;
    enum Mode { SINGLE, DOUBLE, QUADRUPLE, THROUGH, REFUGE }
    enum Departure {
        ANY, SAME, REVERSE;

        boolean allows(GlobalStation origin, RailSectionGraph.Path path) {
            return this == ANY || origin != null && origin.canApproachFrom(path.entry().edge().node2) == (this == SAME);
        }
    }
    /** Plans and tracks belong to the route, shared by every computer on it; the computer field is always SHARED. */
    record Key(UUID computer, UUID route) {
        static final UUID SHARED = new UUID(0, 0);

        static Key of(DispatchData.Line line) {
            return of(line.route);
        }

        static Key of(UUID route) {
            return new Key(SHARED, route);
        }
    }
    record Endpoints(UUID from, UUID to) { }

    record Section(UUID id, List<UUID> starts, List<UUID> ends, Mode mode, BlockPos via, boolean discover,
                   Map<UUID, UUID> passing, List<UUID> reversals, Map<Endpoints, List<UUID>> pairReversals) {
        Section(UUID id, UUID from, UUID to, Mode mode, BlockPos via, boolean discover,
                Map<UUID, UUID> passing, List<UUID> reversals) {
            this(id, List.of(from), List.of(to), mode, via, discover, passing, reversals, Map.of());
        }

        Section(UUID id, UUID from, UUID to, Mode mode, BlockPos via) {
            this(id, from, to, mode, via, false, Map.of(), List.of());
        }

        Section {
            starts = List.copyOf(starts);
            ends = List.copyOf(ends);
            int limit = net.createtraincontrol.train.dispatch.DispatchPlanPayload.MAX_TRACK_PLATFORMS;
            if (starts.isEmpty() || ends.isEmpty() || starts.size() > limit || ends.size() > limit
                    || starts.stream().distinct().count() != starts.size() || ends.stream().distinct().count() != ends.size()
                    || (long) starts.size() * ends.size() > net.createtraincontrol.train.dispatch.DispatchPlanPayload.MAX_TRACK_PAIRS
                    || starts.stream().anyMatch(ends::contains) || passing.size() > LineDispatch.MAX_STOPS || reversals.size() > LineDispatch.MAX_STOPS) {
                throw new IllegalArgumentException("Invalid track endpoints or intermediate platforms");
            }
            passing = Map.copyOf(passing);
            reversals = List.copyOf(reversals);
            pairReversals = Map.copyOf(pairReversals);
            for (var entry : pairReversals.entrySet()) {
                if (!starts.contains(entry.getKey().from()) || !ends.contains(entry.getKey().to()) || entry.getValue().size() > LineDispatch.MAX_STOPS) {
                    throw new IllegalArgumentException("Invalid track connection");
                }
            }
            discover |= starts.size() > 1 || ends.size() > 1;
        }

        UUID from() { return starts.getFirst(); }
        UUID to() { return ends.getFirst(); }

        boolean multiple() { return starts.size() > 1 || ends.size() > 1; }

        Section forPair(Endpoints pair) {
            return new Section(id, pair.from(), pair.to(), mode, via, discover, passing,
                multiple() ? pairReversals.getOrDefault(pair, List.of()) : reversals);
        }

        List<Endpoints> pairs() {
            return starts.stream().flatMap(from -> ends.stream().map(to -> new Endpoints(from, to))).toList();
        }

        boolean sameRole(Section other) {
            return commonPair(other) && mode == other.mode()
                && (mode == Mode.SINGLE || mode == Mode.DOUBLE || java.util.Objects.equals(via, other.via()));
        }

        /** Single and directional main tracks describe the same platform pair in contradictory ways. */
        boolean contradicts(Section other) {
            return commonPair(other) && mode != other.mode()
                && mainTrack(mode) && mainTrack(other.mode());
        }

        private boolean commonPair(Section other) {
            var own = multiple() ? pairReversals.keySet() : Set.of(new Endpoints(from(), to()));
            var theirs = other.multiple() ? other.pairReversals().keySet() : Set.of(new Endpoints(other.from(), other.to()));
            return own.stream().anyMatch(theirs::contains);
        }

        private static boolean mainTrack(Mode mode) {
            return mode == Mode.SINGLE || mode == Mode.DOUBLE || mode == Mode.QUADRUPLE;
        }

        JsonObject json() {
            var encoded = new JsonObject();
            encoded.addProperty("id", id.toString());
            encoded.addProperty("from", from().toString());
            encoded.addProperty("to", to().toString());
            if (multiple()) {
                encoded.add("starts", ids(starts));
                encoded.add("ends", ids(ends));
            }
            encoded.addProperty("mode", mode.name());
            encoded.addProperty("via", via == null ? "" : via.getX() + " " + via.getY() + " " + via.getZ());
            if (discover) {
                encoded.addProperty("discover", true);
                var meetings = new JsonObject();
                passing.forEach((station, platform) -> meetings.addProperty(station.toString(), platform.toString()));
                encoded.add("passing", meetings);
                encoded.add("reversals", ids(reversals));
            }
            return encoded;
        }

        JsonObject savedJson() {
            var saved = json();
            if (multiple()) {
                var pairs = new com.google.gson.JsonArray();
                for (var pair : pairs()) {
                    if (pairReversals.containsKey(pair)) {
                        var entry = new JsonObject();
                        entry.addProperty("from", pair.from().toString());
                        entry.addProperty("to", pair.to().toString());
                        entry.add("reversals", ids(pairReversals.get(pair)));
                        pairs.add(entry);
                    }
                }
                saved.add("pairs", pairs);
            }
            if (mode == Mode.QUADRUPLE) {
                // Older versions can still load these tracks as directional main lines.
                saved.addProperty("mode", Mode.DOUBLE.name());
                saved.addProperty("quadruple", true);
            }
            return saved;
        }

        static Section read(JsonObject data) {
            String text = data.get("via").getAsString().strip();
            BlockPos via = null;
            if (!text.isEmpty()) {
                String[] coordinates = text.split("\\s+");
                if (coordinates.length != 3) {
                    throw new IllegalArgumentException("Requires x y z");
                }
                via = new BlockPos(Integer.parseInt(coordinates[0]), Integer.parseInt(coordinates[1]), Integer.parseInt(coordinates[2]));
                if (Math.abs((long) via.getX()) >= 30_000_000 || Math.abs((long) via.getZ()) >= 30_000_000 || Math.abs((long) via.getY()) > 2048) {
                    throw new IllegalArgumentException("Track coordinate out of range");
                }
            }
            var passing = new HashMap<UUID, UUID>();
            if (data.has("passing")) {
                data.getAsJsonObject("passing").entrySet().forEach(entry ->
                    passing.put(UUID.fromString(entry.getKey()), UUID.fromString(entry.getValue().getAsString())));
            }
            var reversals = new ArrayList<UUID>();
            if (data.has("reversals")) {
                data.getAsJsonArray("reversals").forEach(value -> reversals.add(UUID.fromString(value.getAsString())));
            }
            var pairs = new HashMap<Endpoints, List<UUID>>();
            if (data.has("pairs")) {
                for (var value : data.getAsJsonArray("pairs")) {
                    var pair = value.getAsJsonObject();
                    pairs.put(new Endpoints(uuid(pair, "from"), uuid(pair, "to")), readIds(pair.getAsJsonArray("reversals")));
                }
            }
            return new Section(uuid(data, "id"), endpoints(data, "starts", "from"), endpoints(data, "ends", "to"),
                data.has("quadruple") && data.get("quadruple").getAsBoolean() ? Mode.QUADRUPLE : Mode.valueOf(data.get("mode").getAsString()), via,
                data.has("discover") && data.get("discover").getAsBoolean(), passing, reversals, pairs);
        }

        private static UUID uuid(JsonObject data, String key) {
            return UUID.fromString(data.get(key).getAsString());
        }

        private static List<UUID> endpoints(JsonObject data, String key, String legacy) {
            return data.has(key) ? readIds(data.getAsJsonArray(key)) : List.of(uuid(data, legacy));
        }

        private static List<UUID> readIds(com.google.gson.JsonArray array) {
            var values = new ArrayList<UUID>();
            array.forEach(value -> values.add(UUID.fromString(value.getAsString())));
            return List.copyOf(values);
        }

        private static com.google.gson.JsonArray ids(List<UUID> values) {
            var array = new com.google.gson.JsonArray();
            values.forEach(value -> array.add(value.toString()));
            return array;
        }
    }

    record Passing(UUID station, RailSectionGraph.Path arrive, RailSectionGraph.Path leave) { }

    static List<Passing> passing(DispatchTrackRoute.Leg before, DispatchTrackRoute.Leg after, Map<UUID, GlobalStation> stations,
                                 String dimension) {
        var group = catalog.get(before.to());
        if (group == null || before.reversesAtEnd()) {
            return List.of();
        }
        var main = before.path().exit();
        var mainBlock = main.edge().getEdgeData().getGroupAtPosition(before.path().graph(), main.distance());
        if (!SingleTrackDispatch.normalGroup(mainBlock)) {
            return List.of();
        }
        var result = new ArrayList<Passing>();
        for (UUID id : catalog.keySet().stream().filter(id -> !id.equals(before.to()) && !id.equals(before.from()) && !id.equals(after.to())
                && catalog.get(id).name().key().equals(group.name().key())).sorted().limit(8).toList()) {
            for (var arrival : options(new Leg(after.to(), id), null, stations, dimension, false)) {
                var end = arrival.exit();
                var block = end.edge().getEdgeData().getGroupAtPosition(arrival.graph(), end.distance());
                if (!SingleTrackDispatch.normalGroup(block) || block.equals(mainBlock) || !overlaps(arrival, after.path())) {
                    continue;
                }
                var leave = options(new Leg(id, before.from()), null, stations, dimension, true).stream()
                    .filter(path -> RailSectionGraph.joins(arrival, path) && overlaps(path, before.path())).findFirst().orElse(null);
                if (leave != null && arrival.length() + leave.length() <= 2 * (before.path().length() + after.path().length()) + 32) {
                    result.add(new Passing(id, arrival, leave));
                    break;
                }
            }
        }
        return List.copyOf(result);
    }

    private record Station(RailDiagram.StationName name, String platform) { }
    private record Leg(UUID from, UUID to) {
        Leg reverse() {
            return new Leg(to, from);
        }
    }
    /** One leg between two platforms. Each option starts on a different side of the departure platform. */
    private record Segment(String id, Leg leg, Mode mode, List<RailSectionGraph.Path> options, boolean explicit) {
        RailSectionGraph.Path path() {
            return options.isEmpty() ? null : options.getFirst();
        }

        String option(int index) {
            return index <= 0 ? id : id + "#" + index;
        }
    }

    /** A planned departure: the path, which option it took, or a wait while a changed track is read again. */
    record Route(DiscoveredPath path, int option, boolean waiting) {
        static final Route NONE = new Route(null, 0, false);
        static final Route WAIT = new Route(null, 0, true);
    }
    private record Layout(RailServiceConfig config, Map<String, RailSectionGraph.Path> paths,
                          Map<UUID, GlobalStation> stations, Map<UUID, RailDiagram.StationName> names, Set<UUID> routeStations,
                          Map<Leg, Segment> selected, Set<Leg> single, Map<String, List<UUID>> endpoints,
                          RailDiagram.Topology topology, boolean authored) { }

    private static volatile Map<Key, Layout> layouts = Map.of();
    private static final Map<Key, List<DispatchContinuations.Exit>> exits = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile long layoutRevision;

    static long layoutRevision() {
        return layoutRevision;
    }
    private static volatile Map<UUID, Station> catalog = Map.of();
    private static volatile Map<UUID, GlobalStation> stations = Map.of();
    private static Map<TrackGraph, Integer> checksum = Map.of();
    private static volatile SingleTrackDispatch.Plan singlePlan = SingleTrackDispatch.authored(Map.of(), Map.of());
    private static volatile boolean dirty = true;
    private static volatile long gameTick;

    private DispatchTracks() { }

    static void clear() {
        layouts = Map.of();
        exits.clear();
        stations = Map.of();
        catalog = Map.of();
        checksum = Map.of();
        singlePlan = SingleTrackDispatch.authored(Map.of(), Map.of());
        dirty = true;
    }

    static void invalidate() {
        dirty = true;
    }

    static String stationGroup(UUID id) {
        var station = catalog.get(id);
        return station == null ? id.toString() : station.name().key();
    }

    static String stationName(UUID id) {
        var label = catalog.get(id);
        var station = stations.get(id);
        return label != null ? label.name().label() : station == null ? "" : station.name;
    }

    /** The name shown to passengers: the Navigator station group, or the Create station name. */
    static String stationLabel(GlobalStation station) {
        var label = catalog.get(station.id);
        return label != null ? label.name().label() : station.name;
    }

    static String stationOption(GlobalStation station) {
        var entry = catalog.get(station.id);
        var pos = station.getBlockEntityPos();
        String base = entry == null ? station.name : entry.name().label()
            + (entry.platform().isEmpty() ? "" : " · " + entry.platform()) + " / " + station.name;
        return base + (pos == null ? "" : " [" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "]");
    }

    private static Map<UUID, Station> catalog(Map<UUID, GlobalStation> stations) {
        var byName = new HashMap<String, Station>();
        if (RailwayBackendApi.isActive()) {
            RailwayBackendApi.getAllStationTags().stream().sorted(Comparator.comparing(tag -> tag.getId())).forEach(tag -> {
                var name = new RailDiagram.StationName(tag.getId().toString(), tag.getTagName().get());
                tag.getAllStations().forEach((raw, info) -> byName.putIfAbsent(raw, new Station(name, platform(info))));
            });
        }
        var result = new HashMap<UUID, Station>();
        stations.forEach((id, station) -> result.put(id,
            byName.getOrDefault(station.name, new Station(new RailDiagram.StationName(id.toString(), station.name), ""))));
        return Map.copyOf(result);
    }

    static boolean sameEndpointGroups(Section section, Map<UUID, GlobalStation> stations) {
        return !section.multiple() || shareGroups(section, catalog(stations));
    }

    private static boolean shareGroups(Section section, Map<UUID, Station> labels) {
        return java.util.stream.Stream.of(section.starts(), section.ends()).allMatch(group -> group.stream().allMatch(labels::containsKey)
            && group.stream().map(id -> labels.get(id).name().key()).distinct().count() == 1);
    }

    private static String platform(de.mrjulsen.crn.data.settings.StationTag.StationInfo info) {
        String name = info.platform();
        return name == null ? "" : name;
    }

    static void refresh(DispatchData lines, DispatchPlans saved, long tick) {
        gameTick = tick;
        if (lines.lines.isEmpty()) {
            if (!layouts.isEmpty() || !catalog.isEmpty()) {
                clear();
            }
            return;
        }
        if (!dirty && tick % 40 != 0) {
            return;
        }
        var indexed = RailServices.stationIndex();
        var names = catalog(indexed);
        var latest = new HashMap<TrackGraph, Integer>();
        Create.RAILWAYS.trackNetworks.values().forEach(graph -> latest.put(graph, graph.getChecksum()));
        boolean broken = layouts.values().stream().anyMatch(layout -> layout.paths().values().stream().anyMatch(path -> !path.intact()));
        boolean retry = tick % 200 == 0 && layouts.values().stream()
            .anyMatch(layout -> layout.selected().values().stream().anyMatch(segment -> segment.path() == null));
        if (!dirty && !broken && !retry && checksum.equals(latest) && catalog.equals(names) && stations.equals(indexed)) {
            return;
        }
        // A departure that finds a changed track sets this again while the layout is rebuilt.
        dirty = false;
        stations = indexed;
        catalog = names;
        checksum = Map.copyOf(latest);
        var result = new HashMap<Key, Layout>();
        var single = new HashMap<String, RailSectionGraph.Path>();
        var used = new HashMap<UUID, GlobalStation>();
        for (var line : lines.lines.values()) {
            if (line.route == null) {
                continue;
            }
            var plans = saved.services(line);
            var sections = saved.tracks(line);
            if (plans.isEmpty() && sections.isEmpty()) {
                continue;
            }
            var layout = build(line, plans, sections, indexed, saved.passOnly(line));
            result.put(Key.of(line), layout);
            for (UUID station : layout.routeStations()) {
                var point = layout.stations().get(station);
                if (point != null) {
                    used.put(station, point);
                }
            }
            for (var leg : layout.single()) {
                var segment = layout.selected().get(leg);
                for (int index = 0; index < segment.options().size(); index++) {
                    single.put(segment.option(index), segment.options().get(index));
                }
            }
        }
        layouts = Map.copyOf(result);
        exits.clear();
        layoutRevision++;
        singlePlan = SingleTrackDispatch.authored(single, used);
    }

    static SingleTrackDispatch.Plan singlePlan() {
        return singlePlan;
    }

    static long gameTick() {
        return gameTick;
    }

    private static Layout build(DispatchData.Line line, List<DispatchPlans.Plan> plans, List<Section> sections, Map<UUID, GlobalStation> stations,
                                Set<UUID> passOnly) {
        String route = line.route.toString();
        var resolved = new ArrayList<Segment>();
        var chosen = new LinkedHashMap<Leg, Segment>();
        var paths = new HashMap<String, RailSectionGraph.Path>();
        var activeStations = new java.util.HashSet<UUID>();
        var synthetic = new LinkedHashMap<String, RailServiceConfig.Pattern>();
        var meetings = new ArrayList<RailDiagram.Meeting>();
        var switches = new ArrayList<RailDiagram.Reversal>();
        var reversals = new java.util.HashSet<UUID>();
        var sidings = new java.util.HashSet<UUID>();
        var turnbackTracks = new java.util.LinkedHashSet<RailDiagram.TurnbackTrack>();
        var endpointGroups = new HashMap<String, java.util.LinkedHashSet<UUID>>();
        for (int i = 0; i < sections.size(); i++) {
            var section = sections.get(i);
            var leg = new Leg(section.from(), section.to());
            String id = route + "/" + section.id();
            if (section.multiple()) {
                if (!shareGroups(section, catalog)) {
                    continue;
                }
                if (section.mode() != Mode.THROUGH) {
                    for (var group : List.of(section.starts(), section.ends())) {
                        if (group.size() > 1) {
                            endpointGroups.computeIfAbsent(stationGroup(group.getFirst()), unused -> new java.util.LinkedHashSet<>()).addAll(group);
                        }
                    }
                }
                int pairIndex = 0;
                for (var pair : section.pairs()) {
                    if (section.pairReversals().containsKey(pair)) {
                        String pattern = String.format(java.util.Locale.ROOT, "track/%04d/%03d", i, pairIndex);
                        addDiscovered(section.forPair(pair), id + "/pair/" + pairIndex, pattern, route, stations, line.dimension,
                            resolved, synthetic, meetings, switches, reversals, true);
                    }
                    pairIndex++;
                }
                continue;
            }
            if (section.discover()) {
                String patternKey = String.format(java.util.Locale.ROOT, "track/%04d", i);
                addDiscovered(section, id, patternKey, route, stations, line.dimension, resolved, synthetic, meetings, switches, reversals, false);
                continue;
            }
            var segment = new Segment(id, leg, section.mode(), sectionOptions(section, stations, line.dimension), true);
            resolved.add(segment);
        }
        for (var segment : resolved) {
            var leg = segment.leg();
            var prior = chosen.get(leg);
            if (prior == null || priority(segment.mode()) < priority(prior.mode())) {
                chosen.put(leg, segment);
            }
        }
        for (var plan : plans) {
            for (int i = 0; i < plan.stops().size(); i++) {
                if (!plan.controller(i).equals(Key.of(line))) {
                    continue;
                }
                var leg = new Leg(plan.stops().get(i), plan.stops().get((i + 1) % plan.stops().size()));
                if (chosen.containsKey(leg)) {
                    continue;
                }
                var options = options(leg, null, stations, line.dimension, false);
                var opposite = chosen.get(leg.reverse());
                boolean single = opposite != null && opposite.mode() == Mode.SINGLE
                    && RailSectionGraph.opposite(opposite.path(), options.isEmpty() ? null : options.getFirst());
                // The schedule already stores exact platform UUIDs. With no configured section,
                // the diagram may still show the physical connection to an opposite-facing terminus.
                if (options.isEmpty()) {
                    options = options(leg, null, stations, line.dimension, true);
                }
                var segment = new Segment(route + "/" + leg.from() + "/" + leg.to(), leg, single ? Mode.SINGLE : null, options, single);
                resolved.add(segment);
                chosen.put(leg, segment);
            }
        }
        var sectionsById = new LinkedHashMap<String, RailServiceConfig.Section>();
        var singleTracks = new LinkedHashMap<String, RailServiceConfig.SingleTrack>();
        var paired = new java.util.HashSet<String>();
        var dimension = ResourceLocation.parse(line.dimension);
        for (int i = 0; i < resolved.size(); i++) {
            var segment = resolved.get(i);
            var leg = segment.leg();
            // Before a stopping pattern is saved, read the short patterns in the order the sections were registered.
            String patternKey = String.format(java.util.Locale.ROOT, "section/%04d", i);
            activeStations.add(leg.from());
            activeStations.add(leg.to());
            var role = segment.mode() == Mode.REFUGE ? RailServiceConfig.Role.REFUGE : segment.mode() == Mode.THROUGH
                ? RailServiceConfig.Role.THROUGH : RailServiceConfig.Role.MAIN;
            sectionsById.put(segment.id(), new RailServiceConfig.Section(segment.id(), "", dimension, route, role, List.of(), 0, 0, List.of()));
            if (segment.path() != null) {
                paths.put(segment.id(), segment.path());
            }
            if (segment.mode() == Mode.SINGLE && paired.add(segment.id())) {
                var reverse = chosen.get(leg.reverse());
                String back = reverse != null && (reverse.mode() == null || reverse.mode() == Mode.SINGLE)
                    && RailSectionGraph.opposite(segment.path(), reverse.path()) ? reverse.id() : segment.id() + "/reverse";
                paired.add(back);
                singleTracks.put(segment.id(), new RailServiceConfig.SingleTrack(segment.id(), back));
                if (back.endsWith("/reverse") && reverse == null && segment.path() != null) {
                    var mirrored = RailSectionGraph.reverse(segment.path());
                    if (mirrored != null) {
                        paths.put(back, mirrored);
                        sectionsById.put(back, new RailServiceConfig.Section(back, "", dimension, route, role, List.of(), 0, 0, List.of()));
                        synthetic.put(patternKey + "/reverse", new RailServiceConfig.Pattern(patternKey + "/reverse", "", List.of(
                            call(leg.to(), route, back, false), call(leg.from(), route, null, false)), false));
                    }
                }
            } else if (!segment.explicit() && paired.add(segment.id())) {
                var reverse = chosen.get(leg.reverse());
                if (reverse != null && reverse.mode() == null && RailSectionGraph.opposite(segment.path(), reverse.path())) {
                    paired.add(reverse.id());
                    singleTracks.put(segment.id(), new RailServiceConfig.SingleTrack(segment.id(), reverse.id()));
                }
            }
            if (segment.explicit()) {
                synthetic.put(patternKey, new RailServiceConfig.Pattern(patternKey, "", List.of(
                    call(leg.from(), route, segment.id(), false), call(leg.to(), route, null, false)), false));
            }
        }
        for (var plan : plans) {
            var calls = new ArrayList<RailServiceConfig.Call>();
            for (int i = 0; i < plan.stops().size(); i++) {
                var station = plan.stops().get(i);
                var segment = chosen.get(new Leg(station, plan.stops().get((i + 1) % plan.stops().size())));
                var controller = plan.controller(i);
                calls.add(call(station, controller.route().toString(),
                    controller.equals(Key.of(line)) && segment != null ? segment.id() : null, plan.turnbacks().contains(i)));
            }
            synthetic.put(plan.id().toString(), new RailServiceConfig.Pattern(plan.id().toString(), plan.service(), List.copyOf(calls), true));
            var base = plans.stream().filter(root -> root.id().equals(plan.parent())).findFirst().orElse(null);
            for (int i : plan.reverses()) {
                int previous = Math.floorMod(i - 1, plan.stops().size());
                UUID platform = plan.stops().get(i);
                boolean arrives = plan.controller(previous).equals(Key.of(line));
                boolean departs = plan.controller(i).equals(Key.of(line));
                if (!arrives && !departs) {
                    continue;
                }
                reversals.add(platform);
                boolean siding = plan.siding(i);
                if (siding) {
                    sidings.add(platform);
                }
                var arrival = arrives ? chosen.get(new Leg(plan.stops().get(previous), platform)) : null;
                var departure = departs ? chosen.get(new Leg(platform, plan.stops().get((i + 1) % plan.stops().size()))) : null;
                if (siding && arrival != null) {
                    var origin = stations.get(arrival.leg().from());
                    arrival.options().stream().filter(path -> Departure.SAME.allows(origin, path)).findFirst().ifPresent(path -> paths.put(arrival.id(), path));
                }
                if (departure == null) {
                    continue;
                }
                var origin = stations.get(platform);
                var returning = departure.options().stream().filter(path -> Departure.REVERSE.allows(origin, path)).findFirst();
                if (returning.isEmpty()) {
                    continue;
                }
                paths.put(departure.id(), returning.get());
                if (siding && arrival != null) {
                    switches.add(new RailDiagram.Reversal(arrival.id(), departure.id()));
                } else if (arrival != null && base != null && !base.stops().contains(platform)
                        && base.stops().stream().anyMatch(stop -> stationGroup(stop).equals(stationGroup(platform)))) {
                    turnbackTracks.add(new RailDiagram.TurnbackTrack(platform, arrival.id(), departure.id()));
                }
            }
        }
        var stationSubset = new HashMap<UUID, GlobalStation>();
        var names = new HashMap<UUID, RailDiagram.StationName>();
        var labels = catalog;
        for (UUID id : activeStations) {
            if (stations.containsKey(id)) {
                stationSubset.put(id, stations.get(id));
            }
            if (labels.containsKey(id)) {
                names.put(id, labels.get(id).name());
            }
        }
        // Include Navigator siblings for finding platforms on connected station tracks, even without a service.
        var groups = names.values().stream().map(RailDiagram.StationName::key).collect(java.util.stream.Collectors.toSet());
        labels.forEach((id, label) -> {
            if (groups.contains(label.name().key()) && stations.containsKey(id)) {
                stationSubset.putIfAbsent(id, stations.get(id));
                names.putIfAbsent(id, label.name());
            }
        });
        for (UUID siding : sidings) {
            var station = stations.get(siding);
            if (station != null) {
                names.put(siding, new RailDiagram.StationName(siding.toString(), station.name));
            }
        }
        var config = new RailServiceConfig(Map.of(), Map.copyOf(sectionsById), Map.of(), Map.copyOf(synthetic), Map.of(), List.of(), Map.copyOf(singleTracks));
        var single = new java.util.HashSet<Leg>();
        var declared = resolved.stream().filter(segment -> segment.mode() == Mode.SINGLE).toList();
        chosen.forEach((leg, segment) -> {
            if (segment.mode() == Mode.SINGLE || segment.options().stream()
                    .anyMatch(path -> declared.stream().anyMatch(section -> overlaps(path, section.path())))) {
                single.add(leg);
            }
        });
        var endpoints = new HashMap<String, List<UUID>>();
        endpointGroups.forEach((station, group) -> endpoints.put(station, List.copyOf(group)));
        return new Layout(config, Map.copyOf(paths), Map.copyOf(stationSubset), Map.copyOf(names), Set.copyOf(activeStations), Map.copyOf(chosen), Set.copyOf(single),
            Map.copyOf(endpoints),
            new RailDiagram.Topology(List.copyOf(meetings), List.copyOf(switches), Set.copyOf(reversals), List.copyOf(turnbackTracks), Set.copyOf(sidings),
                !endpoints.isEmpty() || resolved.stream().anyMatch(segment -> segment.mode() == Mode.QUADRUPLE
                    || segment.mode() == Mode.THROUGH || segment.mode() == Mode.REFUGE), passOnly), !sections.isEmpty());
    }

    private static void addDiscovered(Section section, String id, String patternKey, String route, Map<UUID, GlobalStation> stations, String dimension,
                                      List<Segment> resolved, Map<String, RailServiceConfig.Pattern> patterns,
                                      List<RailDiagram.Meeting> meetings, List<RailDiagram.Reversal> switches, Set<UUID> reversals, boolean endpointGroup) {
        var legs = DispatchTrackRoute.find(section, stations, dimension);
        var required = legs.stream().filter(DispatchTrackRoute.Leg::reversesAtEnd).map(DispatchTrackRoute.Leg::to).toList();
        if (legs.isEmpty() || !required.equals(section.reversals())) {
            resolved.add(new Segment(id, new Leg(section.from(), section.to()), section.mode(), List.of(), true));
            return;
        }
        var calls = new ArrayList<RailServiceConfig.Call>();
        reversals.addAll(required);
        for (int i = 0; i < legs.size(); i++) {
            var leg = legs.get(i);
            String piece = id + "/" + i;
            var options = legs.size() == 1 ? sectionOptions(section, stations, dimension) : List.of(leg.path());
            resolved.add(new Segment(piece, new Leg(leg.from(), leg.to()), section.mode(), options.isEmpty() ? List.of(leg.path()) : options, true));
            calls.add(call(leg.from(), route, piece, false));
            if (leg.reversesAtEnd() && i + 1 < legs.size()) {
                switches.add(new RailDiagram.Reversal(piece, id + "/" + (i + 1)));
            }
            UUID alternate = section.passing().get(leg.to());
            if (alternate != null && i + 1 < legs.size()) {
                var after = legs.get(i + 1);
                var choice = passing(leg, after, stations, dimension).stream().filter(option -> option.station().equals(alternate)).findFirst();
                if (choice.isPresent()) {
                    var loop = choice.get();
                    String arrive = piece + "/meet-in", leave = piece + "/meet-out";
                    resolved.add(new Segment(arrive, new Leg(after.to(), alternate), Mode.SINGLE, List.of(loop.arrive()), true));
                    resolved.add(new Segment(leave, new Leg(alternate, leg.from()), Mode.SINGLE, List.of(loop.leave()), true));
                    meetings.add(new RailDiagram.Meeting(piece, id + "/" + (i + 1), arrive, leave));
                }
            }
        }
        calls.add(call(section.to(), route, null, false));
        patterns.put(patternKey, new RailServiceConfig.Pattern(patternKey, "", List.copyOf(calls), false));
        if (legs.size() > 1 && required.isEmpty()
                && (endpointGroup || section.mode() == Mode.THROUGH || section.mode() == Mode.REFUGE || section.mode() == Mode.QUADRUPLE)) {
            // Intermediate station blocks are useful in the diagram even when a service runs all the way through.
            var options = sectionOptions(section, stations, dimension);
            if (!options.isEmpty()) {
                resolved.add(new Segment(id + "/through-run", new Leg(section.from(), section.to()), section.mode(), options, true));
            }
        }
    }

    private static boolean overlaps(RailSectionGraph.Path a, RailSectionGraph.Path b) {
        if (a == null || b == null || a.graph() != b.graph()) {
            return false;
        }
        for (var entry : a.ranges().entrySet()) {
            var own = entry.getValue();
            var other = b.ranges().get(entry.getKey());
            if (other != null && Math.min(own.to(), other.to()) - Math.max(own.from(), other.from()) > .05) {
                return true;
            }
            var edge = entry.getKey();
            var opposite = a.graph().getConnectionsFrom(edge.node2).get(edge.node1);
            var reverse = opposite == null ? null : b.ranges().get(opposite);
            if (reverse != null && Math.min(own.to(), edge.getLength() - reverse.from())
                    - Math.max(own.from(), edge.getLength() - reverse.to()) > .05) {
                return true;
            }
        }
        return false;
    }

    private static int priority(Mode mode) {
        return switch (mode) {
            case SINGLE, DOUBLE, QUADRUPLE -> 0;
            case THROUGH -> 1;
            case REFUGE -> 2;
        };
    }

    private static RailServiceConfig.Call call(UUID station, String route, String section, boolean turnback) {
        return new RailServiceConfig.Call(station, List.of(), route, "", null,
            section == null ? List.of() : List.of(section), turnback);
    }

    /** The shortest connection; used to check a section before it is saved. */
    static RailSectionGraph.Path resolve(Section section, Map<UUID, GlobalStation> stations, String dimension) {
        var options = sectionOptions(section, stations, dimension);
        return options.isEmpty() ? null : options.getFirst();
    }

    private static List<RailSectionGraph.Path> sectionOptions(Section section, Map<UUID, GlobalStation> stations, String dimension) {
        var leg = new Leg(section.from(), section.to());
        var directed = options(leg, section.via(), stations, dimension, false);
        // A single-track designation describes shared rails. An actual departure still checks its arrival side.
        return directed.isEmpty() && section.mode() == Mode.SINGLE
            ? options(leg, section.via(), stations, dimension, true) : directed;
    }

    /** Directional paths used by the forecast. Published paths keep the selected waypoints and branches. */
    static List<RailSectionGraph.Path> forecastPaths(Key key, TrackGraph graph, UUID from, UUID to, String dimension) {
        var origin = graph.getPoint(EdgePointType.STATION, from);
        var target = graph.getPoint(EdgePointType.STATION, to);
        if (from.equals(to) || origin == null || target == null) {
            return List.of();
        }
        var layout = layouts.get(key);
        var leg = new Leg(from, to);
        var segment = layout == null ? null : layout.selected().get(leg);
        if (layout != null && !endpointApproach(layout, from, to)) {
            return List.of();
        }
        var options = segment == null ? options(leg, null, Map.of(from, origin, to, target), dimension, false) : segment.options();
        return options.stream().filter(path -> path.graph() == graph && path.intact()
            && target.canApproachFrom(path.exit().edge().node2)).toList();
    }

    static DiscoveredPath platformPath(Key key, Train train, GlobalStation target, String dimension, Departure direction) {
        return platformPath(key, train, null, target, dimension, direction);
    }

    static DiscoveredPath platformPath(Key key, Train train, UUID plannedOrigin, GlobalStation target, String dimension, Departure direction) {
        var origin = train.getCurrentStation();
        UUID from = origin == null ? plannedOrigin : origin.id;
        var layout = layouts.get(key);
        if (from != null && layout != null && !endpointApproach(layout, from, target.id)) {
            return null;
        }
        if (from != null && configured(key, from, target.id)) {
            var route = navigate(key, from, target, train, direction);
            if (route.path() == null) {
                return null;
            }
            var single = singleSections(key, from, target.id, route.option());
            return origin == null || single.isEmpty() || !RailServices.authoredHold(train, single, target.id, gameTick) ? route.path() : null;
        }
        if (direction == Departure.ANY) {
            return train.navigation.findPathTo(target, Double.MAX_VALUE);
        }
        if (origin == null || origin == target) {
            return null;
        }
        if (layout != null && layout.selected().containsKey(new Leg(origin.id, target.id))) {
            return navigate(key, origin.id, target, train, direction).path();
        }
        for (var option : options(new Leg(origin.id, target.id), null, Map.of(origin.id, origin, target.id, target), dimension, false)) {
            if (direction.allows(origin, option)) {
                var path = follow(option, target, train);
                if (path != null) {
                    return path;
                }
            }
        }
        return null;
    }

    static boolean canReverse(UUID from, UUID at, UUID to, Map<UUID, GlobalStation> stations, String dimension, boolean siding) {
        var arrivals = options(new Leg(from, at), null, stations, dimension, false);
        var departures = options(new Leg(at, to), null, stations, dimension, false);
        return arrivals.stream().anyMatch(arrival -> (!siding || Departure.SAME.allows(stations.get(from), arrival))
            && departures.stream().anyMatch(departure -> Departure.REVERSE.allows(stations.get(at), departure)));
    }

    static boolean connectsOppositePlatform(Section section, Map<UUID, GlobalStation> stations, String dimension) {
        return !options(new Leg(section.from(), section.to()), section.via(), stations, dimension, true).isEmpty();
    }

    /**
     * The shortest connection leaving each side of the departure platform, shortest first. A train
     * with a driving cab at only one end can then take the side it faces instead of failing.
     */
    private static List<RailSectionGraph.Path> options(Leg leg, BlockPos waypoint, Map<UUID, GlobalStation> stations, String dimension,
                                                       boolean diagramOnly) {
        var from = stations.get(leg.from());
        var to = stations.get(leg.to());
        if (from == null || to == null || from.edgeLocation == null || to.edgeLocation == null) {
            return List.of();
        }
        ResourceKey<Level> level = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dimension));
        java.util.function.Predicate<TrackEdge> allowed = edge -> edge.node1.getLocation().getDimension().equals(level)
            && edge.node2.getLocation().getDimension().equals(level);
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            if (graph.getPoint(EdgePointType.STATION, leg.from()) != from || graph.getPoint(EdgePointType.STATION, leg.to()) != to) {
                continue;
            }
            var starts = points(graph, from);
            var ends = points(graph, to).stream().filter(point -> diagramOnly || to.canApproachFrom(point.edge().node2)).toList();
            var via = waypoint == null ? List.<RailSectionGraph.Point>of() : near(graph, waypoint, level);
            var result = new ArrayList<RailSectionGraph.Path>();
            for (var start : starts) {
                RailSectionGraph.Path best = null;
                for (var end : ends) {
                    if (waypoint == null) {
                        best = shorter(best, RailSectionGraph.shortest(graph, start, end, allowed));
                        continue;
                    }
                    for (var point : via) {
                        if (!RailSectionGraph.sameRailSystem(start.edge(), point.edge())) {
                            continue;
                        }
                        var approach = RailSectionGraph.shortest(graph, start, point, allowed);
                        var onward = RailSectionGraph.shortest(graph, point, end, allowed);
                        if (approach == null || onward == null) {
                            continue;
                        }
                        var edges = new ArrayList<>(RailSectionGraph.edges(approach));
                        var rest = RailSectionGraph.edges(onward);
                        edges.addAll(edges.getLast() == rest.getFirst() ? rest.subList(1, rest.size()) : rest);
                        best = shorter(best, RailSectionGraph.path(graph, edges, start, end));
                    }
                }
                if (best != null) {
                    result.add(best);
                }
            }
            if (!result.isEmpty()) {
                result.sort(Comparator.comparingDouble(RailSectionGraph.Path::length));
                return List.copyOf(result);
            }
        }
        return List.of();
    }

    private static RailSectionGraph.Path shorter(RailSectionGraph.Path a, RailSectionGraph.Path b) {
        return b != null && (a == null || b.length() < a.length()) ? b : a;
    }

    static List<RailSectionGraph.Point> points(TrackGraph graph, GlobalStation station) {
        var a = graph.locateNode(station.edgeLocation.getFirst());
        var b = graph.locateNode(station.edgeLocation.getSecond());
        if (a == null || b == null) {
            return List.of();
        }
        var result = new ArrayList<RailSectionGraph.Point>();
        for (var edge : new TrackEdge[] {graph.getConnectionsFrom(a).get(b), graph.getConnectionsFrom(b).get(a)}) {
            if (edge != null && !edge.isInterDimensional()) {
                result.add(new RailSectionGraph.Point(edge, station.getLocationOn(edge)));
            }
        }
        return result;
    }

    static List<RailSectionGraph.Point> near(TrackGraph graph, BlockPos waypoint, ResourceKey<Level> level) {
        var center = Vec3.atBottomCenterOf(waypoint);
        var result = new ArrayList<RailSectionGraph.Point>();
        double best = .81;
        for (var node : graph.getNodes()) {
            if (!node.getDimension().equals(level)) {
                continue;
            }
            for (var edge : graph.getConnectionsFrom(graph.locateNode(node)).values()) {
                if (edge.isInterDimensional()) {
                    continue;
                }
                double maxDistance = edge.getLength() + 1;
                if (center.distanceToSqr(edge.getPosition(null, 0)) > maxDistance * maxDistance
                        || center.distanceToSqr(edge.getPosition(null, 1)) > maxDistance * maxDistance) {
                    continue;
                }
                int steps = edge.isTurn() ? Math.clamp((int) Math.ceil(edge.getLength() * 2), 8, 512) : 1;
                for (int index = 0; index < steps; index++) {
                    var a = edge.getPosition(null, (double) index / steps);
                    var b = edge.getPosition(null, (double) (index + 1) / steps);
                    var delta = b.subtract(a);
                    if (delta.lengthSqr() < 1e-6) {
                        continue;
                    }
                    double t = Math.clamp(center.subtract(a).dot(delta) / delta.lengthSqr(), 0, 1);
                    double distance = center.distanceToSqr(a.add(delta.scale(t)));
                    if (distance > best + 1e-5) {
                        continue;
                    }
                    if (distance < best - 1e-5) {
                        result.clear();
                    }
                    best = Math.min(best, distance);
                    result.add(new RailSectionGraph.Point(edge, (index + t) / steps * edge.getLength()));
                }
            }
        }
        return result.stream().distinct().limit(8).toList();
    }

    static DispatchDiagram diagram(DispatchData.Line line, List<UUID> trains) {
        return diagram(line, trains, null);
    }

    static DispatchDiagram diagram(DispatchData.Line line, List<UUID> trains, StationDoors doors) {
        var key = Key.of(line);
        var layout = layouts.get(key);
        if (layout == null) {
            return DispatchDiagram.EMPTY;
        }
        var where = trains.stream().map(id -> {
            var train = Create.RAILWAYS.trains.get(id);
            return train == null ? null : new RailDiagram.Where(RailSectionGraph.train(train, 0).head(), train.currentStation, null);
        }).toList();
        var diagram = RailDiagram.build(layout.config(), layout.paths(), layout.stations(), layout.names(), line.route.toString(), where, layout.topology(), doors);
        if (!diagram.drawable() || layouts.size() < 2 || LineDispatch.routes.isEmpty()) {
            return diagram;
        }
        var continuations = new ArrayList<DispatchDiagram.Continuation>();
        for (var exit : exits.computeIfAbsent(key, DispatchTracks::findExits)) {
            LineDispatch.routes.stream().filter(route -> route.id().equals(exit.route())).findFirst().ifPresent(route -> {
                String name = net.minecraft.util.StringUtil.truncateStringIfNecessary(route.name(), 64, false);
                if (!name.isBlank() && exit.x() >= -.5f && exit.x() <= diagram.columns() - .5f) {
                    continuations.add(new DispatchDiagram.Continuation(exit.x(), exit.lane(), exit.right(), name, route.color() & 0xffffff));
                }
            });
        }
        return diagram.withContinuations(List.copyOf(continuations));
    }

    private static List<DispatchContinuations.Exit> findExits(Key key) {
        var others = new HashMap<UUID, List<RailDiagram.Placement>>();
        layouts.forEach((other, layout) -> {
            if (!other.route().equals(key.route())) {
                others.computeIfAbsent(other.route(), unused -> new ArrayList<>()).addAll(diagramTracks(other, layout));
            }
        });
        return DispatchContinuations.find(diagramTracks(key, layouts.get(key)), others);
    }

    private static List<RailDiagram.Placement> diagramTracks(Key key, Layout layout) {
        return RailDiagram.tracks(layout.config(), layout.paths(), layout.stations(), layout.names(), key.route().toString(), layout.topology());
    }

    static boolean authored(DispatchData.Line line) {
        var layout = layouts.get(Key.of(line));
        return layout != null && layout.authored();
    }

    static List<UUID> endpointPlatforms(Key key, UUID station) {
        var layout = layouts.get(key);
        return layout == null ? List.of() : layout.endpoints().getOrDefault(stationGroup(station), List.of());
    }

    private static boolean endpointApproach(Layout layout, UUID from, UUID target) {
        var platforms = layout.endpoints().get(stationGroup(target));
        if (platforms == null || registered(layout, from, target)) {
            return true;
        }
        return platforms.stream().noneMatch(platform -> registered(layout, from, platform));
    }

    private static boolean registered(Layout layout, UUID from, UUID target) {
        var segment = layout.selected().get(new Leg(from, target));
        return segment != null && segment.explicit();
    }

    static boolean configured(Key key, UUID from, UUID to) {
        var layout = layouts.get(key);
        var segment = layout == null ? null : layout.selected().get(new Leg(from, to));
        return segment != null && (segment.explicit() || layout.single().contains(segment.leg()) || layout.topology().turnbacks().stream()
            .anyMatch(track -> track.arrival().equals(segment.id()) || track.departure().equals(segment.id())));
    }

    /**
     * Follows the registered connection. When a track piece on it was rebuilt since the layout was read,
     * the train waits for the next layout instead of reporting a failed navigation.
     */
    static Route navigate(Key key, UUID from, GlobalStation to, Train train) {
        return navigate(key, from, to, train, Departure.ANY);
    }

    static Route navigate(Key key, UUID from, GlobalStation to, Train train, Departure direction) {
        var layout = layouts.get(key);
        var segment = layout == null ? null : layout.selected().get(new Leg(from, to.id));
        if (segment == null) {
            return Route.NONE;
        }
        var origin = direction == Departure.ANY ? null : train.graph.getPoint(EdgePointType.STATION, from);
        DiscoveredPath best = null;
        int chosen = 0;
        boolean stale = false;
        for (int index = 0; index < segment.options().size(); index++) {
            var path = segment.options().get(index);
            if (path.graph() != train.graph || !path.intact()) {
                stale = true;
                continue;
            }
            if (!to.canApproachFrom(path.exit().edge().node2)
                    || !direction.allows(origin, path)) {
                continue;
            }
            var found = follow(path, to, train);
            if (found != null && (best == null || found.cost < best.cost)) {
                best = found;
                chosen = index;
            }
        }
        if (best != null) {
            return new Route(best, chosen, false);
        }
        if (stale) {
            invalidate();
            return Route.WAIT;
        }
        return Route.NONE;
    }

    private static DiscoveredPath follow(RailSectionGraph.Path path, GlobalStation to, Train train) {
        DiscoveredPath best = null;
        var edges = RailSectionGraph.edges(path);
        for (boolean forward : new boolean[] {true, false}) {
            if (train.navigation.destination != null && train.navigation.destinationBehindTrain == forward
                    || (forward ? !train.hasForwardConductor() : !train.doubleEnded || !train.hasBackwardConductor())) {
                continue;
            }
            var point = forward ? train.carriages.getFirst().getLeadingPoint() : train.carriages.getLast().getTrailingPoint();
            var edge = forward ? point.edge : point.edge == null ? null : train.graph.getConnectionsFrom(point.edge.node2).get(point.edge.node1);
            int first = edges.indexOf(edge);
            if (first < 0) {
                continue;
            }
            var range = path.ranges().get(edge);
            double distance = forward ? point.position : edge.getLength() - point.position;
            double remaining = path.length() - (range.offset() + distance - range.from());
            if (remaining < .0001 || distance < range.from() - 16) {
                continue;
            }
            var switches = new ArrayList<Couple<TrackNode>>();
            for (int i = first + 1; i < edges.size(); i++) {
                var prior = edges.get(i - 1);
                var step = edges.get(i);
                long options = train.graph.getConnectionsFrom(prior.node2).values().stream().filter(prior::canTravelTo).limit(2).count();
                if (options > 1) {
                    switches.add(Couple.create(step.node1, step.node2));
                }
            }
            if (best == null || remaining < best.cost) {
                best = new DiscoveredPath(forward ? remaining : -remaining, remaining, switches, to);
            }
        }
        return best;
    }

    static List<String> singleSections(Key key, UUID from, UUID to) {
        return singleSections(key, from, to, 0);
    }

    /** The single-line sections of the option a departure actually takes. */
    static List<String> singleSections(Key key, UUID from, UUID to, int option) {
        var layout = layouts.get(key);
        var leg = new Leg(from, to);
        var segment = layout == null ? null : layout.selected().get(leg);
        return segment == null || !layout.single().contains(leg) ? List.of() : List.of(segment.option(option));
    }
}
