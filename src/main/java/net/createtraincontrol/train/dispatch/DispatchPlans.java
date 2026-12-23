package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload.Status;
import net.createtraincontrol.train.TrainMascon;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/** Server-owned service definitions and train assignments authored at an in-world control panel. */
public final class DispatchPlans extends SavedData {
    static final int MAX_TEXT = 48, MAX_PLANS = 32, MAX_OPTIONS = 256, MAX_ASSIGNED = 64, MAX_QUERY = 48;
    /** Characters of settings sent in one packet; the codec allows 131,072. */
    static final int VIEW_LIMIT = 120_000;
    /** A train missing this long was disassembled; its assignment is removed. */
    static final long ORPHAN_TICKS = 6_000;
    static final String STATION = "CfsDispatchStation";
    private static final String TECHNICAL_STOP = "CfsDispatchTechnicalStop";
    private static final String TURNBACK = "CfsDispatchTurnback";
    private static final String REVERSE = "CfsDispatchReverse";
    private static final String ACTUAL = "CfsDispatchActualPlatform";
    private static final Factory<DispatchPlans> FACTORY = new Factory<>(DispatchPlans::new, DispatchPlans::load);

    /** The colours a type may set for three-colour LED boards: red, orange, green (the boards' own LED shades). */
    public static final List<Integer> LED_COLORS = List.of(0xff3030, 0xff9a1a, 0x3dff4a);

    record Plan(UUID id, UUID computer, UUID route, String service, String destination, int color, List<UUID> stops,
                Set<Integer> turnbacks, Set<Integer> technicalStops, Map<Integer, DispatchTracks.Key> outgoing, long revision,
                UUID parent, String variant, Set<Integer> reverses, int priority, int ledColor) {
        UUID serviceId() {
            return parent == null ? id : parent;
        }

        Plan withService(Plan root) {
            return new Plan(id, computer, route, root.service(), destination, root.color(), stops, turnbacks, technicalStops, outgoing,
                revision, parent, variant, reverses, root.priority(), root.ledColor());
        }

        DispatchTracks.Key home() {
            return DispatchTracks.Key.of(route);
        }

        DispatchTracks.Key controller(int index) {
            return outgoing.getOrDefault(index, home());
        }

        boolean callsOn(int index, DispatchTracks.Key line) {
            return controller(index).equals(line) || controller(Math.floorMod(index - 1, stops.size())).equals(line);
        }

        String callKey(int index) {
            return stops.get(index) + "/" + stops.get((index + 1) % stops.size());
        }

        boolean siding(int index) {
            return reverses.contains(index) && technicalStops.contains(index);
        }

        boolean fixedPlatform(int index) {
            return siding(index) || siding((index + 1) % stops.size()) || siding(Math.floorMod(index - 1, stops.size()));
        }

        int passengerTerminus(int next) {
            int lastPassenger = -1;
            for (int offset = 0; offset < stops.size(); offset++) {
                int index = (next + offset) % stops.size();
                if (!technicalStops.contains(index)) {
                    lastPassenger = index;
                }
                if (turnbacks.contains(index) && (lastPassenger >= 0 || !siding(index))) {
                    return lastPassenger;
                }
            }
            return -1;
        }

        String destination(int next, List<String> names) {
            int terminus = passengerTerminus(next);
            if (terminus >= 0) {
                return names.get(terminus);
            }
            if (!destination.isEmpty()) {
                return destination;
            }
            for (int offset = 0; offset < stops.size(); offset++) {
                int index = (next + offset) % stops.size();
                if (!technicalStops.contains(index)) {
                    return names.get(index);
                }
            }
            return "";
        }
    }
    record Binding(Plan plan, DispatchTracks.Key controller, String dimension, boolean active, boolean compiled,
                           int next, List<String> names, String singleTrack) { }
    private record Publication(Schedule schedule, long since) { }

    private final Map<UUID, Plan> plans = new HashMap<>();
    private final Map<UUID, UUID> assignments = new HashMap<>();
    private final Map<DispatchTracks.Key, List<DispatchTracks.Section>> tracks = new HashMap<>();
    private final Map<DispatchTracks.Key, Map<UUID, Integer>> platformRules = new HashMap<>();
    /** Each line's own edit number, so an edit on one line does not reject an open editor on another. */
    private final Map<DispatchTracks.Key, Long> lineRevisions = new HashMap<>();
    private final Map<UUID, Long> missing = new HashMap<>();
    private long revision;
    private static volatile Map<UUID, Binding> live = Map.of();
    private static final Map<UUID, Publication> awaiting = new java.util.concurrent.ConcurrentHashMap<>();
    /** Trains whose owner was told once that no service is assigned; cleared when one is. */
    private static final Set<UUID> told = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile boolean published;

    static DispatchPlans get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "cfs_dispatch_plans");
    }

    static void clear() {
        live = Map.of();
        awaiting.clear();
        told.clear();
        published = false;
        DispatchTracks.clear();
        DispatchPlatforms.clear();
        DispatchOvertakes.clear();
    }

    void publish(DispatchData dispatch) {
        purgeOrphans();
        var next = new HashMap<UUID, Binding>();
        assignments.forEach((train, id) -> {
            var plan = plans.get(id);
            var line = plan == null ? null : dispatch.controller(plan.route());
            if (line != null) {
                var target = Create.RAILWAYS.trains.get(train);
                boolean compiled = target != null && compiled(plan, target);
                int stop = nextStop(plan, target, compiled);
                var key = controller(plan, target, compiled, stop);
                var operating = dispatch.controller(key.route());
                var single = DispatchTracks.singleSections(key, plan.stops().get(Math.floorMod(stop - 1, plan.stops().size())), plan.stops().get(stop));
                boolean active = plan.route().equals(line.route) && mayLink(line, operating) && key.route().equals(operating.route)
                    && operating.powered && operating.enabled && !operating.holds(train)
                    && (target == null || operating.admin || operating.owner.equals(target.owner));
                next.put(train, new Binding(plan, key, line.dimension, active, compiled, stop, plan.stops().stream().map(DispatchTracks::stationName).toList(),
                    single.isEmpty() ? "" : RailServices.authoredStatus(train, single)));
            }
        });
        live = Map.copyOf(next);
        DispatchPlatforms.publish(platformRules, dispatch);
        DispatchOvertakes.publish(live, dispatch);
        published = true;
        awaiting.entrySet().removeIf(entry -> !next.containsKey(entry.getKey()) || !Create.RAILWAYS.trains.containsKey(entry.getKey())
            || DispatchTracks.gameTick() - entry.getValue().since() >= 40);
    }

    /** Re-assembly gives a train a new ID, so a lasting gap in Create's train list releases its assignment. */
    private void purgeOrphans() {
        long now = DispatchTracks.gameTick();
        missing.keySet().removeIf(train -> !assignments.containsKey(train) || Create.RAILWAYS.trains.containsKey(train));
        boolean removed = false;
        for (var train : List.copyOf(assignments.keySet())) {
            if (Create.RAILWAYS.trains.containsKey(train)) {
                continue;
            }
            long since = missing.computeIfAbsent(train, ignored -> now);
            if (now - since >= ORPHAN_TICKS) {
                var plan = plans.get(assignments.remove(train));
                missing.remove(train);
                if (plan != null) {
                    touch(DispatchTracks.Key.of(plan.route()));
                }
                removed = true;
            }
        }
        if (removed) {
            setDirty();
        }
    }

    private void touch(DispatchTracks.Key key) {
        revision++;
        lineRevisions.put(key, revision);
    }

    long revision(DispatchData.Line line) {
        return lineRevisions.getOrDefault(DispatchTracks.Key.of(line), 0L);
    }

    private static boolean compiled(Plan plan, Train train) {
        var schedule = train.runtime.schedule;
        return schedule != null && !schedule.entries.isEmpty()
            && schedule.entries.getFirst().instruction instanceof DispatchFollowInstruction follow && follow.matches(plan, train.id);
    }

    private static int nextStop(Plan plan, Train train, boolean compiled) {
        if (train == null || train.runtime.schedule == null || train.runtime.schedule.entries.isEmpty()) {
            return 0;
        }
        int index = train.runtime.currentEntry;
        if (compiled) {
            if (train.runtime.state == ScheduleRuntime.State.POST_TRANSIT) {
                index++;
            }
            return Math.floorMod((index <= 0 ? 1 : index) - 1, plan.stops().size());
        }
        var station = train.navigation.destination;
        int stop = station == null ? -1 : plan.stops().indexOf(station.id);
        return stop < 0 ? 0 : stop;
    }

    private static DispatchTracks.Key controller(Plan plan, Train train, boolean compiled, int next) {
        if (!compiled) {
            int at = train == null || train.currentStation == null ? -1 : plan.stops().indexOf(train.currentStation);
            return at < 0 ? plan.home() : plan.controller(at);
        }
        return plan.controller(Math.floorMod(next - 1, plan.stops().size()));
    }

    static UUID route(UUID train) {
        var current = live.get(train);
        return current == null ? null : current.controller().route();
    }

    static String pattern(UUID train) {
        var binding = live.get(train);
        return binding == null ? "" : pattern(binding.plan());
    }

    static String pattern(Plan plan) { return "managed:" + plan.id(); }

    static List<LineDispatch.Call> calls(Plan plan, DispatchData.Line line) {
        var result = new ArrayList<LineDispatch.Call>();
        for (int i = 0; i < plan.stops().size(); i++) {
            if (!plan.callsOn(i, DispatchTracks.Key.of(line))) {
                continue;
            }
            UUID station = plan.stops().get(i);
            String label = DispatchTracks.stationName(station);
            String key = station + "/" + (i + 1);
            result.add(new LineDispatch.Call(i + 1, plan.callKey(i), key, key, label, label,
                LineDispatch.UNKNOWN, LineDispatch.UNKNOWN, 0, LineDispatch.UNKNOWN));
        }
        return List.copyOf(result);
    }

    static boolean belongs(UUID train, DispatchData.Line line) {
        return line != null && belongs(train, line.route);
    }

    static boolean belongs(UUID train, UUID route) {
        var current = live.get(train);
        return current != null && current.controller().route().equals(route);
    }

    static Plan assignedPlan(UUID train) {
        var current = live.get(train);
        return current == null ? null : current.plan();
    }

    static RailServices.Sign sign(UUID train, int entry, RailServices.Sign prior) {
        var current = train == null ? null : live.get(train);
        if (current == null) {
            return prior;
        }
        var plan = current.plan();
        int next = current.compiled() && entry >= 1 && entry <= plan.stops().size() ? entry % plan.stops().size() : current.next();
        String destination = plan.destination(next, current.names());
        var single = current.singleTrack().isEmpty() && prior != null ? prior.singleTrack() : current.singleTrack();
        return new RailServices.Sign(plan.serviceId(), plan.service(), plan.service(), plan.color(), plan.ledColor(), destination,
            prior == null ? "" : prior.section(), prior == null ? 0 : prior.departures(), prior == null ? 0 : prior.target(),
            prior == null ? 0 : prior.period(), prior != null && prior.unresolved(), prior == null ? "" : prior.pending(),
            single);
    }

    static boolean onLine(GlobalStation station, String dimension) {
        var key = station.getBlockEntityDimension();
        if (key == null && station.edgeLocation != null && station.edgeLocation.getFirst().dimension.equals(station.edgeLocation.getSecond().dimension)) {
            key = station.edgeLocation.getFirst().dimension;
        }
        return key != null && dimension.equals(key.location().toString());
    }

    JsonObject snapshot(DispatchData.Line line, Player player, UUID selected) {
        return snapshot(line, player, selected, "", "");
    }

    /**
     * The editor's data. Long station and train lists are cut down until the packet fits; the editor then
     * asks the server to search, and every station already used by a service or section keeps its name.
     */
    JsonObject snapshot(DispatchData.Line line, Player player, UUID selected, String stationQuery, String trainQuery) {
        int options = MAX_OPTIONS, assigned = MAX_ASSIGNED;
        while (true) {
            var result = snapshot(line, player, selected, query(stationQuery), query(trainQuery), options, assigned);
            if (result.toString().length() <= VIEW_LIMIT || options <= 8) {
                return result;
            }
            options /= 2;
            assigned = Math.max(4, assigned / 2);
        }
    }

    private static String query(String text) {
        String value = text == null ? "" : text.strip().toLowerCase(java.util.Locale.ROOT);
        return value.length() > MAX_QUERY ? value.substring(0, MAX_QUERY) : value;
    }

    private JsonObject snapshot(DispatchData.Line line, Player player, UUID selected, String stationQuery, String trainQuery,
                                int optionLimit, int assignedLimit) {
        var result = new JsonObject();
        result.addProperty("revision", revision(line));
        result.addProperty("routeId", line.route.toString());
        result.addProperty("route", LineDispatch.routes.stream().filter(route -> route.id().equals(line.route)).map(LineDispatch.Route::name)
            .findFirst().orElse(""));
        var linked = new JsonArray();
        var dispatch = DispatchData.get(player.getServer());
        dispatch.lines.values().stream().filter(other -> other != line && other.route != null && !other.route.equals(line.route) && mayLink(line, other))
            .map(other -> other.route).distinct().sorted().forEach(route -> {
                String name = LineDispatch.routes.stream().filter(known -> known.id().equals(route)).map(LineDispatch.Route::name)
                    .findFirst().orElse(route.toString());
                var choice = option(DispatchTracks.Key.SHARED, name);
                choice.addProperty("route", route.toString());
                linked.add(choice);
            });
        result.add("linked", linked);
        result.addProperty("stationQuery", stationQuery);
        result.addProperty("trainQuery", trainQuery);
        if (selected != null) {
            result.addProperty("selected", selected.toString());
        }
        boolean truncated = false;
        var eligibleStations = availableStations(line);
        var rules = platformRules.getOrDefault(DispatchTracks.Key.of(line), Map.of());
        var platforms = new JsonObject();
        rules.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(rule -> platforms.addProperty(rule.getKey().toString(), rule.getValue()));
        result.add("platforms", platforms);
        var definitions = new JsonArray();
        var referenced = new java.util.HashSet<UUID>(rules.keySet());
        for (var plan : definitions(line)) {
            var definition = json(plan);
            var members = assignments.entrySet().stream().filter(entry -> entry.getValue().equals(plan.id())).map(Map.Entry::getKey)
                .map(train -> {
                    var entity = Create.RAILWAYS.trains.get(train);
                    return option(train, entity == null ? train.toString() : entity.name.getString());
                }).sorted(Comparator.comparing((JsonObject option) -> option.get("name").getAsString())
                    .thenComparing(option -> option.get("id").getAsString())).toList();
            var shown = new JsonArray();
            members.stream().limit(assignedLimit).forEach(shown::add);
            definition.add("assigned", shown);
            definition.addProperty("assignedCount", members.size());
            truncated |= members.size() > assignedLimit;
            definitions.add(definition);
            referenced.addAll(plan.stops());
        }
        result.add("plans", definitions);
        var sections = new JsonArray();
        for (var section : tracks(line)) {
            sections.add(section.json());
            referenced.addAll(section.starts());
            referenced.addAll(section.ends());
        }
        result.add("tracks", sections);
        var known = new JsonObject();
        for (UUID id : referenced) {
            var station = eligibleStations.get(id);
            if (station != null) {
                known.add(id.toString(), stationOption(station));
            }
        }
        result.add("known", known);
        var stations = new JsonArray();
        var matching = eligibleStations.entrySet().stream()
            .filter(entry -> stationQuery.isEmpty() || DispatchTracks.stationOption(entry.getValue()).toLowerCase(java.util.Locale.ROOT).contains(stationQuery))
            .sorted(Comparator.<Map.Entry<UUID, GlobalStation>, String>comparing(entry -> DispatchTracks.stationName(entry.getKey()))
                .thenComparing(Map.Entry::getKey)).toList();
        matching.stream().limit(optionLimit).forEach(entry -> stations.add(stationOption(entry.getValue())));
        truncated |= matching.size() > optionLimit;
        result.add("stations", stations);
        var trains = new JsonArray();
        var assignable = Create.RAILWAYS.trains.values().stream().filter(train -> mayAssign(line, player, train))
            .filter(train -> trainQuery.isEmpty() || train.name.getString().toLowerCase(java.util.Locale.ROOT).contains(trainQuery))
            .sorted(Comparator.comparing((Train train) -> train.name.getString()).thenComparing(train -> train.id)).toList();
        assignable.stream().limit(optionLimit).forEach(train -> {
            var option = option(train.id, train.name.getString());
            var id = assignments.get(train.id);
            if (id != null) {
                option.addProperty("plan", id.toString());
            }
            trains.add(option);
        });
        truncated |= assignable.size() > optionLimit;
        result.add("trains", trains);
        result.addProperty("truncated", truncated);
        return result;
    }

    /** The search text with platform and position, plus the name shown to passengers. */
    private static JsonObject stationOption(GlobalStation station) {
        var option = option(station.id, DispatchTracks.stationOption(station));
        String label = DispatchTracks.stationLabel(station);
        option.addProperty("label", label.substring(0, Math.min(100, label.length())));
        return option;
    }

    JsonObject trackPreview(DispatchData.Line line, JsonObject draft) {
        var section = DispatchTracks.Section.read(draft);
        var stations = availableStations(line);
        var variants = DispatchTrackRoute.variants(section, stations, line.dimension);
        var result = new JsonObject();
        result.addProperty("connected", DispatchTrackRoute.covers(section, variants.keySet()) && DispatchTracks.sameEndpointGroups(section, stations));
        var stops = new JsonArray();
        var intermediate = new java.util.LinkedHashMap<UUID, JsonObject>();
        for (var legs : variants.values()) {
            for (int i = 0; i + 1 < legs.size(); i++) {
                var leg = legs.get(i);
                var station = stations.get(leg.to());
                if (station == null || intermediate.size() >= LineDispatch.MAX_STOPS && !intermediate.containsKey(station.id)) {
                    continue;
                }
                var option = intermediate.computeIfAbsent(station.id, unused -> {
                    var entry = stationOption(station);
                    entry.addProperty("reversal", false);
                    entry.add("alternatives", new JsonArray());
                    return entry;
                });
                if (leg.reversesAtEnd()) {
                    option.addProperty("reversal", true);
                }
                if (section.mode() == DispatchTracks.Mode.SINGLE) {
                    var alternatives = option.getAsJsonArray("alternatives");
                    DispatchTracks.passing(leg, legs.get(i + 1), stations, line.dimension).stream()
                        .filter(passing -> !passOnly(DispatchTracks.Key.of(line), passing.station()))
                        .map(passing -> stationOption(stations.get(passing.station())))
                        .filter(candidate -> !alternatives.contains(candidate)).forEach(alternatives::add);
                }
            }
        }
        intermediate.values().forEach(stops::add);
        result.add("intermediate", stops);
        return result;
    }

    List<Plan> definitions(DispatchData.Line line) {
        return plans.values().stream().filter(plan -> plan.route().equals(line.route))
            .sorted(Comparator.comparing(Plan::service).thenComparing(Plan::serviceId)
                .thenComparing(plan -> plan.parent() != null).thenComparing(Plan::variant).thenComparing(Plan::id)).toList();
    }

    List<Plan> services(DispatchData.Line line) {
        var key = DispatchTracks.Key.of(line);
        return plans.values().stream().filter(plan -> plan.home().equals(key) || plan.outgoing().containsValue(key))
            .sorted(Comparator.comparing(Plan::id)).toList();
    }

    private static boolean mayLink(DispatchData.Line home, DispatchData.Line other) {
        return other != null && home.owner.equals(other.owner) && home.dimension.equals(other.dimension);
    }

    Set<UUID> passOnly(DispatchData.Line line) {
        return platformRules.getOrDefault(DispatchTracks.Key.of(line), Map.of()).entrySet().stream()
            .filter(entry -> entry.getValue() == DispatchPlatforms.PASS_ONLY).map(Map.Entry::getKey).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private boolean passOnly(DispatchTracks.Key key, UUID station) {
        return platformRules.getOrDefault(key, Map.of()).getOrDefault(station, 0) == DispatchPlatforms.PASS_ONLY;
    }

    List<DispatchTracks.Section> tracks(DispatchData.Line line) {
        return tracks.getOrDefault(DispatchTracks.Key.of(line), List.of());
    }

    private static JsonObject option(UUID id, String name) {
        var option = new JsonObject();
        option.addProperty("id", id.toString());
        option.addProperty("name", name.substring(0, Math.min(100, name.length())));
        return option;
    }

    private static Map<UUID, GlobalStation> availableStations(DispatchData.Line line) {
        var stations = RailServices.stationIndex();
        var result = new HashMap<UUID, GlobalStation>();
        stations.forEach((id, station) -> {
            if (onLine(station, line.dimension)) {
                result.put(id, station);
            }
        });
        return result;
    }

    private static boolean mayAssign(DispatchData.Line line, Player player, Train train) {
        if (train == null || !(player.hasPermissions(2) || player.getUUID().equals(train.owner))
                || !(line.admin || line.owner.equals(train.owner)) || train.graph == null) {
            return false;
        }
        // The carriages' own dimensions; scanning every track node per train was slow on large networks.
        // Only a train without carriages falls back to its graph.
        if (train.carriages.isEmpty()) {
            return train.graph.getNodes().stream().anyMatch(node -> line.dimension.equals(node.getDimension().location().toString()));
        }
        for (var carriage : train.carriages) {
            for (var dimension : carriage.getPresentDimensions()) {
                if (line.dimension.equals(dimension.location().toString())) {
                    return true;
                }
            }
        }
        return false;
    }

    Status edit(DispatchData.Line line, Player player, long expected, String action, JsonObject input) {
        return edit(DispatchData.get(player.getServer()), line, player, expected, action, input);
    }

    Status edit(DispatchData dispatch, DispatchData.Line line, Player player, long expected, String action, JsonObject input) {
        var key = DispatchTracks.Key.of(line);
        if (expected != revision(line)) {
            return Status.CONFLICT;
        }
        try {
            if (action.equals("platform_rank")) {
                UUID station = UUID.fromString(input.get("station").getAsString());
                int rank = input.get("rank").getAsInt();
                var rules = new HashMap<>(platformRules.getOrDefault(key, Map.of()));
                if (rank < 0 || rank > DispatchPlatforms.PASS_ONLY || rank > 0 && !availableStations(line).containsKey(station)) {
                    return Status.INVALID;
                }
                if (rank == DispatchPlatforms.PASS_ONLY && (services(line).stream().anyMatch(plan ->
                        java.util.stream.IntStream.range(0, plan.stops().size())
                            .anyMatch(i -> plan.stops().get(i).equals(station) && plan.callsOn(i, key)))
                        || tracks(line).stream().anyMatch(section -> section.passing().containsValue(station) || section.reversals().contains(station)))) {
                    return Status.PASS_ONLY_IN_USE;
                }
                if (rank == 0) {
                    rules.remove(station);
                } else {
                    if (rules.size() >= 128 && !rules.containsKey(station)) {
                        return Status.LIMIT;
                    }
                    rules.put(station, rank);
                }
                platformRules.put(key, Map.copyOf(rules));
                DispatchTracks.invalidate();
                touch(key);
                setDirty();
                return Status.SAVED;
            }
            if (action.equals("track_save") || action.equals("track_delete")) {
                var sections = new ArrayList<>(tracks(line));
                var value = input.getAsJsonObject("track");
                var id = UUID.fromString(value.get("id").getAsString());
                if (action.equals("track_delete")) {
                    if (!sections.removeIf(section -> section.id().equals(id))) {
                        return Status.INVALID;
                    }
                } else {
                    var section = DispatchTracks.Section.read(value);
                    var available = availableStations(line);
                    if (!section.starts().stream().allMatch(available::containsKey) || !section.ends().stream().allMatch(available::containsKey)) {
                        return Status.TRACK_ENDPOINTS;
                    }
                    if (!DispatchTracks.sameEndpointGroups(section, available)) {
                        return Status.TRACK_ENDPOINT_GROUP;
                    }
                    var variants = section.discover() ? DispatchTrackRoute.variants(section, available, line.dimension)
                        : Map.<DispatchTracks.Endpoints, List<DispatchTrackRoute.Leg>>of();
                    if (section.multiple() && !DispatchTrackRoute.covers(section, variants.keySet())) {
                        return Status.TRACK_ENDPOINT_UNCONNECTED;
                    }
                    if (section.discover() ? variants.isEmpty() : DispatchTracks.resolve(section, available, line.dimension) == null) {
                        if (section.mode() != DispatchTracks.Mode.SINGLE && DispatchTracks.connectsOppositePlatform(section, available, line.dimension)) {
                            return Status.TRACK_APPROACH;
                        }
                        return section.via() == null ? Status.TRACK_UNREACHABLE : Status.TRACK_VIA;
                    }
                    if (section.passing().values().stream().anyMatch(station -> passOnly(key, station))
                            || variants.values().stream().flatMap(List::stream).anyMatch(leg -> leg.reversesAtEnd() && passOnly(key, leg.to()))) {
                        return Status.PASS_ONLY_STOP;
                    }
                    if (section.discover()) {
                        var matched = new java.util.HashSet<UUID>();
                        for (var legs : variants.values()) {
                            for (int i = 0; i + 1 < legs.size() && matched.size() < section.passing().size(); i++) {
                                var leg = legs.get(i);
                                UUID alternate = section.passing().get(leg.to());
                                if (alternate != null && section.mode() == DispatchTracks.Mode.SINGLE
                                        && DispatchTracks.passing(leg, legs.get(i + 1), available, line.dimension).stream()
                                            .anyMatch(passing -> passing.station().equals(alternate))) {
                                    matched.add(leg.to());
                                }
                            }
                        }
                        if (matched.size() != section.passing().size()) {
                            return Status.TRACK_PASSING;
                        }
                        var switches = new HashMap<DispatchTracks.Endpoints, List<UUID>>();
                        variants.forEach((pair, legs) -> switches.put(pair, legs.stream().filter(DispatchTrackRoute.Leg::reversesAtEnd)
                            .map(DispatchTrackRoute.Leg::to).toList()));
                        section = new DispatchTracks.Section(section.id(), section.starts(), section.ends(), section.mode(), section.via(), true,
                            section.passing(), switches.getOrDefault(new DispatchTracks.Endpoints(section.from(), section.to()), List.of()),
                            section.multiple() ? switches : Map.of());
                    }
                    var accepted = section;
                    var others = sections.stream().filter(prior -> !prior.id().equals(id)).toList();
                    if (others.size() >= DispatchTracks.MAX_SECTIONS || others.stream().anyMatch(prior -> prior.sameRole(accepted))) {
                        return Status.TRACK_DUPLICATE;
                    }
                    if (others.stream().anyMatch(prior -> prior.contradicts(accepted))) {
                        return Status.TRACK_CONFLICT;
                    }
                    int index = java.util.stream.IntStream.range(0, sections.size())
                        .filter(i -> sections.get(i).id().equals(id)).findFirst().orElse(sections.size());
                    if (index == sections.size()) {
                        sections.add(section);
                    } else {
                        sections.set(index, section);
                    }
                }
                tracks.put(key, List.copyOf(sections));
                touch(key);
                setDirty();
                DispatchTracks.invalidate();
                return Status.SAVED;
            }
            UUID id = input.has("id") ? UUID.fromString(input.get("id").getAsString()) : null;
            var old = id == null ? null : plans.get(id);
            if (id != null && (old == null || !old.route().equals(line.route))) {
                return Status.INVALID;
            }
            switch (action) {
                case "save" -> {
                    if (old == null && plans.values().stream().filter(plan -> plan.route().equals(line.route)).count() >= MAX_PLANS) {
                        return Status.LIMIT;
                    }
                    var stops = new ArrayList<UUID>();
                    var available = availableStations(line);
                    for (var value : input.getAsJsonArray("stops")) {
                        UUID station = UUID.fromString(value.getAsString());
                        if (!available.containsKey(station) || stops.size() >= LineDispatch.MAX_STOPS
                                || !stops.isEmpty() && station.equals(stops.getLast())) {
                            return Status.STOPS;
                        }
                        stops.add(station);
                    }
                    if (stops.stream().distinct().count() < 2 || stops.getFirst().equals(stops.getLast())
                            || Create.RAILWAYS.trackNetworks.values().stream().noneMatch(graph ->
                                stops.stream().allMatch(station -> graph.getPoint(EdgePointType.STATION, station) != null))) {
                        return Status.STOPS;
                    }
                    UUID planId = old == null ? UUID.randomUUID() : old.id();
                    UUID parent = old != null ? old.parent() : input.has("parent") ? UUID.fromString(input.get("parent").getAsString()) : null;
                    Plan root = parent == null ? null : plans.get(parent);
                    if (parent != null && (root == null || root.parent() != null || !root.home().equals(key))) {
                        return Status.SHORT_PARENT;
                    }
                    String service = root == null ? required(input.get("service").getAsString()) : root.service();
                    String variant = root == null ? "" : required(input.get("variant").getAsString());
                    if (root != null && plans.values().stream().anyMatch(other -> parent.equals(other.parent()) && !other.id().equals(planId)
                            && variant.equalsIgnoreCase(other.variant()))) {
                        return Status.SHORT_DUPLICATE;
                    }
                    var turnbacks = new java.util.HashSet<Integer>();
                    if (input.has("turnbacks")) {
                        for (var value : input.getAsJsonArray("turnbacks")) {
                            int index = value.getAsInt();
                            if (index < 0 || index >= stops.size()) {
                                return Status.STOPS;
                            }
                            turnbacks.add(index);
                        }
                        if (turnbacks.size() == 1) {
                            return Status.TURNBACKS;
                        }
                    }
                    var reverses = new java.util.HashSet<Integer>();
                    var technicalStops = new java.util.HashSet<Integer>();
                    if (input.has("technicalStops")) {
                        for (var value : input.getAsJsonArray("technicalStops")) {
                            int index = value.getAsInt();
                            if (index < 0 || index >= stops.size()) {
                                return Status.STOPS;
                            }
                            technicalStops.add(index);
                        }
                    }
                    if (input.has("reverses")) {
                        for (var value : input.getAsJsonArray("reverses")) {
                            int index = value.getAsInt();
                            if (!turnbacks.contains(index)) {
                                return Status.STOPS;
                            }
                            reverses.add(index);
                        }
                    }
                    if (root != null) {
                        if (turnbacks.size() != 2) {
                            return Status.SHORT_TURNBACKS;
                        }
                        var terminals = root.turnbacks().stream().map(i -> DispatchTracks.stationGroup(root.stops().get(
                            root.siding(i) ? Math.floorMod(i - 1, root.stops().size()) : i))).collect(java.util.stream.Collectors.toSet());
                        var intermediate = turnbacks.stream().filter(i -> !terminals.contains(DispatchTracks.stationGroup(stops.get(
                            reverses.contains(i) && technicalStops.contains(i) ? Math.floorMod(i - 1, stops.size()) : i)))).toList();
                        if (intermediate.isEmpty()) {
                            return Status.SHORT_TURNBACKS;
                        }
                        reverses.addAll(intermediate);
                    }
                    for (int index : reverses) {
                        int previous = Math.floorMod(index - 1, stops.size());
                        int next = (index + 1) % stops.size();
                        boolean siding = technicalStops.contains(index);
                        if (siding && (technicalStops.contains(previous) || technicalStops.contains(next) || reverses.contains(previous))) {
                            return Status.SIDING_STOPS;
                        }
                        if (!DispatchTracks.canReverse(stops.get(previous), stops.get(index), stops.get(next), available, line.dimension, siding)) {
                            return siding ? Status.SIDING_ROUTE : root == null ? Status.REVERSE_ROUTE : Status.SHORT_UNREACHABLE;
                        }
                    }
                    String destination = input.has("destination") ? input.get("destination").getAsString().strip() : "";
                    if (destination.length() > MAX_TEXT || destination.codePoints().anyMatch(Character::isISOControl)) {
                        return Status.INVALID;
                    }
                    int color = root == null ? Integer.parseInt(input.get("color").getAsString(), 16) : root.color();
                    if (color < 0 || color > 0xffffff) {
                        return Status.INVALID;
                    }
                    var outgoing = new HashMap<Integer, DispatchTracks.Key>();
                    if (input.has("outgoing")) {
                        for (var item : input.getAsJsonObject("outgoing").entrySet()) {
                            int index = Integer.parseInt(item.getKey());
                            var value = item.getValue().getAsJsonObject();
                            UUID destinationRoute = UUID.fromString(value.get("route").getAsString());
                            var other = dispatch.lines.values().stream()
                                .filter(candidate -> destinationRoute.equals(candidate.route) && mayLink(line, candidate)).findFirst().orElse(null);
                            if (index < 0 || index >= stops.size() || other == null
                                    || destinationRoute.equals(line.route)) {
                                return Status.THROUGH_ROUTE;
                            }
                            outgoing.put(index, DispatchTracks.Key.of(destinationRoute));
                        }
                    }
                    for (int i = 0; i < stops.size(); i++) {
                        UUID station = stops.get(i);
                        if (passOnly(outgoing.getOrDefault(i, key), station)
                                || passOnly(outgoing.getOrDefault(Math.floorMod(i - 1, stops.size()), key), station)) {
                            return Status.PASS_ONLY_STOP;
                        }
                    }
                    // the type's colour on three-colour LED boards: one of LED_COLORS, or -1 to take it from the colour
                    int ledColor = root != null ? root.ledColor() : input.has("ledColor") ? input.get("ledColor").getAsInt() : old == null ? -1 : old.ledColor();
                    if (ledColor != -1 && !LED_COLORS.contains(ledColor)) {
                        return Status.INVALID;
                    }
                    int priority = root == null ? input.has("priority") ? input.get("priority").getAsInt() : old == null ? 0 : old.priority() : root.priority();
                    if (priority < 0 || priority > 99) {
                        return Status.INVALID;
                    }
                    var updated = new Plan(planId, DispatchTracks.Key.SHARED, line.route, service, destination, color, List.copyOf(stops),
                        Set.copyOf(turnbacks), Set.copyOf(technicalStops), Map.copyOf(outgoing), revision + 1, parent, variant, Set.copyOf(reverses), priority, ledColor);
                    plans.put(planId, updated);
                    if (root == null) {
                        plans.replaceAll((otherId, other) -> planId.equals(other.parent()) ? other.withService(updated) : other);
                    }
                    DispatchTracks.invalidate();
                }
                case "delete" -> {
                    if (old == null || assignments.containsValue(id)) {
                        return Status.ASSIGNED;
                    }
                    if (plans.values().stream().anyMatch(plan -> id.equals(plan.parent()))) {
                        return Status.SHORT_PARENT_IN_USE;
                    }
                    plans.remove(id);
                    DispatchTracks.invalidate();
                }
                case "assign", "unassign" -> {
                    UUID train = UUID.fromString(input.get("train").getAsString());
                    var target = Create.RAILWAYS.trains.get(train);
                    if (target == null ? action.equals("assign") : !mayAssign(line, player, target)) {
                        return Status.INVALID;
                    }
                    if (action.equals("unassign")) {
                        var prior = plans.get(assignments.get(train));
                        if (prior == null || !prior.route().equals(line.route)) {
                            return Status.INVALID;
                        }
                        assignments.remove(train);
                    } else {
                        if (old == null) {
                            return Status.INVALID;
                        }
                        var previous = plans.get(assignments.put(train, id));
                        if (previous != null && !previous.route().equals(line.route)) {
                            touch(DispatchTracks.Key.of(previous.route()));
                        }
                    }
                }
                default -> {
                    return Status.INVALID;
                }
            }
        } catch (RuntimeException invalid) {
            return Status.INVALID;
        }
        touch(key);
        setDirty();
        return Status.SAVED;
    }

    private static String required(String input) {
        String text = input.strip();
        if (text.isEmpty() || text.length() > MAX_TEXT || text.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid service text");
        }
        return text;
    }

    static JsonObject json(Plan plan) {
        var result = option(plan.id(), plan.service());
        if (plan.parent() != null) {
            result.addProperty("parent", plan.parent().toString());
            result.addProperty("variant", plan.variant());
        }
        result.addProperty("destination", plan.destination());
        result.addProperty("priority", plan.priority());
        result.addProperty("color", String.format(java.util.Locale.ROOT, "%06x", plan.color()));
        result.addProperty("ledColor", plan.ledColor());
        var stops = new JsonArray();
        plan.stops().forEach(id -> stops.add(id.toString()));
        result.add("stops", stops);
        var turnbacks = new JsonArray();
        plan.turnbacks().stream().sorted().forEach(turnbacks::add);
        result.add("turnbacks", turnbacks);
        var technicalStops = new JsonArray();
        plan.technicalStops().stream().sorted().forEach(technicalStops::add);
        result.add("technicalStops", technicalStops);
        if (!plan.reverses().isEmpty()) {
            var reverses = new JsonArray();
            plan.reverses().stream().sorted().forEach(reverses::add);
            result.add("reverses", reverses);
        }
        var outgoing = new JsonObject();
        plan.outgoing().forEach((index, controller) -> {
            var value = new JsonObject();
            value.addProperty("id", controller.computer().toString());
            value.addProperty("route", controller.route().toString());
            outgoing.add(index.toString(), value);
        });
        result.add("outgoing", outgoing);
        return result;
    }

    static boolean follows(Schedule schedule) {
        return schedule != null && schedule.entries.stream().anyMatch(entry -> entry.instruction instanceof DispatchFollowInstruction);
    }

    /** At a safe departure point, replace the opt-in item instruction with the assigned Create timetable. */
    static boolean beforeDeparture(Train train) {
        var schedule = train.runtime.schedule;
        if (!follows(schedule)) {
            return false;
        }
        var binding = live.get(train.id);
        if (binding == null) {
            // Re-assembly gives the train a new ID; tell the owner once instead of waiting in silence.
            if (published && told.add(train.id)) {
                train.status.displayInformation("crt_dispatch_unassigned", true);
            }
            return true;
        }
        told.remove(train.id);
        if (!binding.active() || train.derailed || train.manualTick || TrainMascon.session(train) != null) {
            return true;
        }
        var plan = binding.plan();
        var first = schedule.entries.getFirst().instruction;
        boolean installed = first instanceof DispatchFollowInstruction follow && follow.installedFor(train.id);
        if (installed && compiled(plan, train) && schedule.entries.size() == plan.stops().size() + 1) {
            if (!plan.outgoing().isEmpty() && !binding.controller().equals(controller(plan, train, true, nextStop(plan, train, true)))) {
                return true;
            }
            var pending = awaiting.get(train.id);
            return pending != null && pending.schedule() == schedule;
        }
        if (train.graph == null || train.carriages.isEmpty() || Math.abs(train.speed) > .0001
                || train.navigation.destination != null || train.navigation.waitingForSignal != null) {
            return true;
        }
        var at = train.getCurrentStation();
        if (at == null && installed) {
            return false; // Finish the active leg using the previous schedule.
        }
        var compiled = compile(plan, train, binding.dimension());
        if (compiled != null) {
            if (at != null && (plan.stops().contains(at.id) || compiled.entries.stream().anyMatch(entry ->
                    entry.instruction instanceof DestinationInstruction destination
                        && destination.getData().hasUUID(ACTUAL) && at.id.equals(destination.getData().getUUID(ACTUAL))))) {
                awaiting.put(train.id, new Publication(compiled, DispatchTracks.gameTick()));
            }
            train.runtime.setSchedule(compiled, train.runtime.isAutoSchedule);
        }
        return true;
    }

    static void published(UUID id, Schedule schedule) {
        if (schedule != null) {
            awaiting.computeIfPresent(id, (key, publication) -> publication.schedule() == schedule ? null : publication);
        }
    }

    static int departureStop(Train train) {
        var schedule = train.runtime.schedule;
        var station = train.currentStation;
        if (station == null || !follows(schedule) || schedule.entries.size() < 2) {
            return -1;
        }
        int previous = train.runtime.currentEntry <= 1 ? schedule.entries.size() - 1 : train.runtime.currentEntry - 1;
        return station.equals(actualStopAt(train, previous)) ? previous : -1;
    }

    static Schedule compile(Plan plan, Train train, String dimension) {
        var compiled = new Schedule();
        compiled.cyclic = true;
        var marker = new DispatchFollowInstruction();
        marker.bind(plan, train.id);
        LineDispatch.migrateSpacing(train);
        compiled.entries.add(new ScheduleEntry(marker, List.of()));
        for (int i = 0; i < plan.stops().size(); i++) {
            UUID id = plan.stops().get(i);
            var station = train.graph.getPoint(EdgePointType.STATION, id);
            if (station == null || !onLine(station, dimension)) {
                return null;
            }
            var instruction = new DestinationInstruction();
            instruction.getData().putString("Text", station.name);
            instruction.getData().putUUID(STATION, id);
            if (plan.technicalStops().contains(i)) {
                instruction.getData().putBoolean(TECHNICAL_STOP, true);
            }
            if (plan.turnbacks().contains(i)) {
                instruction.getData().putBoolean(TURNBACK, true);
            }
            if (plan.reverses().contains(i)) {
                instruction.getData().putBoolean(REVERSE, true);
            }
            compiled.entries.add(new ScheduleEntry(instruction, List.of(List.of())));
        }
        var at = train.getCurrentStation();
        int current = at == null ? -1 : plan.stops().indexOf(at.id);
        if (at != null) {
            int previous = departureStop(train);
            if (current < 0 && previous > 0) {
                UUID nominal = stopAt(train, previous);
                current = plan.stops().indexOf(nominal);
            }
            var installed = train.runtime.schedule;
            if (previous > 0 && previous < installed.entries.size()) {
                // Preserve the direction when the same platform occurs in both schedules.
                UUID arrivedFrom = previous == 1 ? stopAt(train, installed.entries.size() - 1) : stopAt(train, previous - 1);
                for (int index = 0; index < plan.stops().size(); index++) {
                    if (DispatchTracks.stationGroup(at.id).equals(DispatchTracks.stationGroup(plan.stops().get(index))) && plan.stops().get(Math.floorMod(index - 1, plan.stops().size())).equals(arrivedFrom)) {
                        current = index;
                        break;
                    }
                }
            }
        }
        if (current >= 0 && at != null) {
            compiled.entries.get(current + 1).instruction.getData().putUUID(ACTUAL, at.id);
        }
        compiled.savedProgress = current < 0 ? 1 : (current + 1) % plan.stops().size() + 1;
        return compiled;
    }

    static Integer outgoingColor(Train train, int entry) {
        var binding = live.get(train.id);
        if (binding == null || entry < 1 || entry > binding.plan().stops().size()
                || !compiled(binding.plan(), train)) {
            return null;
        }
        UUID route = binding.plan().controller(entry - 1).route();
        return LineDispatch.routes.stream().filter(line -> line.id().equals(route))
            .map(LineDispatch.Route::color).findFirst().orElse(null);
    }

    public static UUID stopAt(Train train, int index) {
        var data = callData(train, index);
        return data == null ? null : data.getUUID(STATION);
    }

    static UUID actualStopAt(Train train, int index) {
        var data = callData(train, index);
        return data == null ? null : data.getUUID(data.hasUUID(ACTUAL) ? ACTUAL : STATION);
    }

    private static CompoundTag callData(Train train, int index) {
        var schedule = train == null ? null : train.runtime.schedule;
        if (index < 1 || schedule == null || index >= schedule.entries.size()
                || !(schedule.entries.getFirst().instruction instanceof DispatchFollowInstruction follow) || !follow.installedFor(train.id)) {
            return null;
        }
        var data = schedule.entries.get(index).instruction.getData();
        return data.hasUUID(STATION) ? data : null;
    }

    public static boolean technicalStop(Train train, int entry) {
        var data = callData(train, entry);
        return data != null && data.getBoolean(TECHNICAL_STOP);
    }

    private static boolean siding(CompoundTag data) {
        return data != null && data.getBoolean(REVERSE) && data.getBoolean(TECHNICAL_STOP);
    }

    public static boolean arrivalOnly(Train train, int entry) {
        if (callData(train, entry) == null) {
            return false;
        }
        int next = entry + 1 < train.runtime.schedule.entries.size() ? entry + 1 : 1;
        return siding(callData(train, next));
    }

    public static boolean turnback(Train train, int entry) {
        var data = callData(train, entry);
        if (data == null) {
            return false;
        }
        if (data.getBoolean(TURNBACK)) {
            return true;
        }
        // Installed schedules from before these flags were saved still carry their assigned plan's turnbacks.
        var current = live.get(train.id);
        return current != null && current.compiled() && current.plan().turnbacks().contains(entry - 1);
    }

    public static boolean atTechnicalStop(Train train) {
        var schedule = train == null ? null : train.runtime.schedule;
        var station = train == null ? null : train.currentStation;
        if (station == null || schedule == null || schedule.entries.isEmpty()
                || !(schedule.entries.getFirst().instruction instanceof DispatchFollowInstruction)) {
            return false;
        }
        int entry = train.runtime.state == ScheduleRuntime.State.POST_TRANSIT ? train.runtime.currentEntry : departureStop(train);
        var data = callData(train, entry);
        return data != null && station.equals(actualStopAt(train, entry)) && data.getBoolean(TECHNICAL_STOP);
    }

    /** Called at the normal Create destination instruction, only for a centrally compiled station UUID. */
    public static DiscoveredPath navigate(ScheduleRuntime runtime, UUID expected) {
        var train = runtime.train;
        if (!train.hasForwardConductor() && !train.hasBackwardConductor()) {
            train.status.missingConductor();
            runtime.startCooldown();
            return null;
        }
        var station = train.graph == null ? null : train.graph.getPoint(EdgePointType.STATION, expected);
        if (station == null) {
            train.status.failedNavigationNoTarget(runtime.schedule.entries.get(runtime.currentEntry).instruction.getSummary().getSecond().getString());
            runtime.startCooldown();
            return null;
        }
        var binding = live.get(train.id);
        UUID from = null;
        DispatchTracks.Key key = null;
        Plan plan = null;
        int origin = -1;
        if (binding != null && runtime.schedule.entries.getFirst().instruction instanceof DispatchFollowInstruction follow
                && follow.matches(binding.plan(), train.id)) {
            plan = binding.plan();
            origin = Math.floorMod(runtime.currentEntry - 2, plan.stops().size());
            from = actualStopAt(train, origin + 1);
            if (from == null) {
                from = plan.stops().get(origin);
            }
            key = plan.controller(origin);
        }
        var departing = callData(train, departureStop(train));
        var direction = DispatchTracks.Departure.ANY;
        if (train.navigation.destination == null && departing != null) {
            if (departing.getBoolean(REVERSE)) {
                direction = DispatchTracks.Departure.REVERSE;
            } else if (siding(callData(train, runtime.currentEntry))) {
                direction = DispatchTracks.Departure.SAME;
            }
        }
        boolean reverse = direction == DispatchTracks.Departure.REVERSE;
        if (reverse && (!train.doubleEnded || !train.hasForwardConductor() || !train.hasBackwardConductor())) {
            train.status.missingConductor();
            runtime.startCooldown();
            return null;
        }
        int destinationIndex = plan == null ? -1 : (origin + 1) % plan.stops().size();
        boolean fixed = plan != null && plan.fixedPlatform(destinationIndex);
        if (plan != null && !fixed && DispatchPlatforms.controlled(key, expected)) {
            UUID onward = plan.stops().get((origin + 2) % plan.stops().size());
            UUID refuge = DispatchOvertakes.refuge(train, destinationIndex, true).orElse(null);
            // Create navigates again after a long wait at a signal. A train that is already on its way keeps the platform it chose,
            // unless an overtake now needs another one, so a changing forecast cannot send it back and forth.
            var data = callData(train, runtime.currentEntry);
            UUID previous = train.getCurrentStation() == null && data != null && data.hasUUID(ACTUAL) ? data.getUUID(ACTUAL) : null;
            var path = DispatchPlatforms.select(train, key, from, expected, plan.controller(destinationIndex), onward, binding.dimension(), direction,
                plan.reverses().contains(destinationIndex), refuge, previous);
            if (path == null) {
                train.status.failedNavigation();
                runtime.startCooldown();
                return null;
            }
            callData(train, runtime.currentEntry).putUUID(ACTUAL, path.destination.id);
            return path;
        }
        boolean stopped = train.navigation.destination == null && train.currentStation != null;
        if (stopped && (fixed || reverse) && !DispatchPlatforms.available(train, station)) {
            return null;
        }
        if (direction != DispatchTracks.Departure.ANY) {
            if (key == null) {
                return null;
            }
            var path = DispatchTracks.platformPath(key, train, station, binding.dimension(), direction);
            if (path == null) {
                runtime.startCooldown();
                return null;
            }
            callData(train, runtime.currentEntry).putUUID(ACTUAL, path.destination.id);
            return path;
        }
        boolean configured = key != null && (train.navigation.destination != null || from.equals(train.currentStation))
            && DispatchTracks.configured(key, from, expected);
        var route = configured ? DispatchTracks.navigate(key, from, station, train) : null;
        if (route != null && route.waiting()) {
            return null; // A track piece on the registered connection changed; wait for the layout to be read again.
        }
        var path = configured ? route.path() : train.navigation.findPathTo(station, Double.MAX_VALUE);
        if (path == null) {
            train.status.failedNavigation();
            runtime.startCooldown();
        } else if (configured && train.navigation.destination == null && train.currentStation != null) {
            var single = DispatchTracks.singleSections(key, from, expected, route.option());
            if (!single.isEmpty() && RailServices.authoredHold(train, single, expected, DispatchTracks.gameTick())) {
                return null;
            }
        }
        if (path != null) {
            callData(train, runtime.currentEntry).putUUID(ACTUAL, path.destination.id);
        }
        return path;
    }

    /**
     * True while a train of higher priority, which does not call here, stands stopped at a signal whose block this train occupies, e.g. a local on the
     * main platform with the express held outside because no refuge platform was free.
     */
    static boolean blocksHigher(Train train) {
        var binding = live.get(train.id);
        if (binding == null || !binding.active() || !binding.compiled() || train.getCurrentStation() == null) {
            return false;
        }
        String here = DispatchTracks.stationGroup(train.getCurrentStation().id);
        for (var entry : live.entrySet()) {
            var other = entry.getValue();
            if (other.plan().priority() <= binding.plan().priority() || !other.active() || !other.compiled()
                    || other.plan().stops().stream().anyMatch(stop -> DispatchTracks.stationGroup(stop).equals(here))) {
                continue; // A higher train that calls here waits for the platform like anyone else.
            }
            var express = Create.RAILWAYS.trains.get(entry.getKey());
            var waiting = express == null ? null : express.navigation.waitingForSignal;
            if (waiting == null || express.graph != train.graph || express.derailed || express.runtime.paused || express.manualTick
                    || Math.abs(express.speed) >= .01 || express.navigation.ticksWaitingForSignal < 20) {
                continue;
            }
            var signal = express.graph.getPoint(com.simibubi.create.content.trains.graph.EdgePointType.SIGNAL, waiting.getFirst());
            if (signal == null) {
                continue;
            }
            for (var id : List.of(signal.groups.getFirst(), signal.groups.getSecond())) {
                var group = Create.RAILWAYS.signalEdgeGroups.get(id);
                if (group != null && group.trains.contains(train)) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean waitForHigher(Train train) {
        return priorityHold(train).isPresent();
    }

    static java.util.Optional<DispatchOvertakes.Decision> priorityHold(Train train) {
        int entry = departureStop(train);
        return entry > 0 && !siding(callData(train, entry)) && !arrivalOnly(train, entry)
            ? DispatchOvertakes.decision(train, entry - 1, false) : java.util.Optional.empty();
    }

    static boolean forecastsOvertakes(Train train) {
        var binding = live.get(train.id);
        if (binding == null || !binding.active() || !binding.compiled()) {
            return false;
        }
        int index = departureStop(train) - 1;
        var plan = binding.plan();
        var berth = train.getCurrentStation();
        if (berth == null || index < 0 || index >= plan.stops().size() || plan.siding(index) || arrivalOnly(train, index + 1)) {
            return false;
        }
        var key = plan.controller(Math.floorMod(index - 1, plan.stops().size()));
        boolean terminal = plan.turnbacks().contains(index);
        return (terminal || DispatchPlatforms.shelters(train, key, plan.stops().get(index)).contains(berth))
            && DispatchPlatforms.overtakingTracks(train, key, plan.stops().get(index), terminal).stream()
                .anyMatch(other -> DispatchPlatforms.independent(train, berth, other));
    }

    static DispatchPlans load(CompoundTag root, HolderLookup.Provider lookup) {
        var saved = new DispatchPlans();
        saved.revision = root.getLong("Revision");
        for (Tag value : root.getList("Plans", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) value;
            try {
                var stops = new ArrayList<UUID>();
                for (Tag stop : tag.getList("Stops", Tag.TAG_STRING)) {
                    stops.add(UUID.fromString(stop.getAsString()));
                }
                var outgoing = new HashMap<Integer, DispatchTracks.Key>();
                for (Tag item : tag.getList("Outgoing", Tag.TAG_COMPOUND)) {
                    var link = (CompoundTag) item;
                    int index = link.getInt("Index");
                    if (index >= 0 && index < stops.size()) {
                        outgoing.put(index, DispatchTracks.Key.of(link.getUUID("Route")));
                    }
                }
                var plan = new Plan(tag.getUUID("Id"), DispatchTracks.Key.SHARED, tag.getUUID("Route"), required(tag.getString("Service")),
                    tag.getString("Destination"), tag.getInt("Color"), List.copyOf(stops),
                    java.util.Arrays.stream(tag.getIntArray("Turnbacks")).filter(index -> index >= 0 && index < stops.size()).boxed()
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()),
                    java.util.Arrays.stream(tag.getIntArray("TechnicalStops")).filter(index -> index >= 0 && index < stops.size()).boxed()
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()), Map.copyOf(outgoing), tag.getLong("Revision"),
                    tag.hasUUID("Parent") ? tag.getUUID("Parent") : null, tag.hasUUID("Parent") ? required(tag.getString("Variant")) : "",
                    java.util.Arrays.stream(tag.getIntArray("Reverses")).filter(index -> index >= 0 && index < stops.size()).boxed()
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()), Math.clamp(tag.getInt("Priority"), 0, 99),
                    tag.contains("LedColor") && LED_COLORS.contains(tag.getInt("LedColor")) ? tag.getInt("LedColor") : -1);
                if (plan.stops().size() >= 2 && plan.stops().size() <= LineDispatch.MAX_STOPS) {
                    saved.plans.put(plan.id(), plan);
                }
            } catch (IllegalArgumentException ignored) {
                // One invalid record cannot affect other services.
            }
        }
        saved.plans.values().removeIf(plan -> {
            if (plan.parent() == null) {
                return false;
            }
            var parent = saved.plans.get(plan.parent());
            return parent == null || parent.parent() != null || !parent.home().equals(plan.home());
        });
        saved.plans.replaceAll((id, plan) -> plan.parent() == null ? plan : plan.withService(saved.plans.get(plan.parent())));
        for (Tag value : root.getList("Assignments", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) value;
            if (tag.hasUUID("Train") && tag.hasUUID("Plan") && saved.plans.containsKey(tag.getUUID("Plan"))) {
                saved.assignments.put(tag.getUUID("Train"), tag.getUUID("Plan"));
            }
        }
        for (Tag value : root.getList("PlatformRules", Tag.TAG_COMPOUND)) {
            if (value instanceof CompoundTag tag && tag.hasUUID("Computer") && tag.hasUUID("Route")) {
                var ranks = new HashMap<UUID, Integer>();
                for (Tag item : tag.getList("Platforms", Tag.TAG_COMPOUND)) {
                    if (item instanceof CompoundTag platform && platform.hasUUID("Station") && ranks.size() < 128) {
                        int rank = platform.getInt("Rank");
                        if (rank >= 1 && rank <= DispatchPlatforms.PASS_ONLY) {
                            ranks.put(platform.getUUID("Station"), rank);
                        }
                    }
                }
                saved.platformRules.putIfAbsent(DispatchTracks.Key.of(tag.getUUID("Route")), Map.copyOf(ranks));
            }
        }
        for (Tag value : root.getList("TrackLayouts", Tag.TAG_COMPOUND)) {
            if (value instanceof CompoundTag tag && tag.hasUUID("Computer") && tag.hasUUID("Route")) {
                var key = DispatchTracks.Key.of(tag.getUUID("Route"));
                var sections = new ArrayList<DispatchTracks.Section>();
                var encodedSections = tag.get("SectionRecords") instanceof ListTag records ? records
                    : tag.get("Sections") instanceof ListTag list ? list : new ListTag();
                for (Tag encoded : encodedSections) {
                    try {
                        if (encoded instanceof CompoundTag record) {
                            var section = com.google.gson.JsonParser.parseString(record.getString("Section")).getAsJsonObject();
                            var pairs = new JsonArray();
                            for (Tag pair : record.getList("Pairs", Tag.TAG_STRING)) {
                                pairs.add(com.google.gson.JsonParser.parseString(pair.getAsString()));
                            }
                            section.add("pairs", pairs);
                            sections.add(DispatchTracks.Section.read(section));
                        } else {
                            sections.add(DispatchTracks.Section.read(com.google.gson.JsonParser.parseString(encoded.getAsString()).getAsJsonObject()));
                        }
                    } catch (RuntimeException ignored) {
                        // Ignore malformed entries independently.
                    }
                }
                if (sections.size() <= DispatchTracks.MAX_SECTIONS) {
                    saved.tracks.merge(key, List.copyOf(sections), (kept, added) -> added.size() > kept.size() ? added : kept);
                }
            }
        }
        for (Tag value : root.getList("LineRevisions", Tag.TAG_COMPOUND)) {
            if (value instanceof CompoundTag tag && tag.hasUUID("Computer") && tag.hasUUID("Route")) {
                saved.lineRevisions.merge(DispatchTracks.Key.of(tag.getUUID("Route")), tag.getLong("Revision"), Math::max);
            }
        }
        return saved;
    }

    @Override
    public CompoundTag save(CompoundTag root, HolderLookup.Provider lookup) {
        root.putLong("Revision", revision);
        var definitions = new ListTag();
        plans.values().forEach(plan -> {
            var tag = new CompoundTag();
            tag.putUUID("Id", plan.id());
            tag.putUUID("Computer", plan.computer());
            tag.putUUID("Route", plan.route());
            tag.putString("Service", plan.service());
            tag.putString("Destination", plan.destination());
            tag.putInt("Color", plan.color());
            tag.putInt("LedColor", plan.ledColor());
            tag.putInt("Priority", plan.priority());
            tag.putLong("Revision", plan.revision());
            if (plan.parent() != null) {
                tag.putUUID("Parent", plan.parent());
                tag.putString("Variant", plan.variant());
            }
            if (!plan.reverses().isEmpty()) {
                tag.putIntArray("Reverses", plan.reverses().stream().mapToInt(Integer::intValue).sorted().toArray());
            }
            tag.putIntArray("Turnbacks", plan.turnbacks().stream().mapToInt(Integer::intValue).sorted().toArray());
            tag.putIntArray("TechnicalStops", plan.technicalStops().stream().mapToInt(Integer::intValue).sorted().toArray());
            var stops = new ListTag();
            plan.stops().forEach(id -> stops.add(StringTag.valueOf(id.toString())));
            tag.put("Stops", stops);
            if (!plan.outgoing().isEmpty()) {
                var outgoing = new ListTag();
                plan.outgoing().forEach((index, controller) -> {
                    var link = new CompoundTag();
                    link.putInt("Index", index);
                    link.putUUID("Computer", controller.computer());
                    link.putUUID("Route", controller.route());
                    outgoing.add(link);
                });
                tag.put("Outgoing", outgoing);
            }
            definitions.add(tag);
        });
        root.put("Plans", definitions);
        var trains = new ListTag();
        assignments.forEach((train, plan) -> {
            var tag = new CompoundTag();
            tag.putUUID("Train", train);
            tag.putUUID("Plan", plan);
            trains.add(tag);
        });
        root.put("Assignments", trains);
        var layouts = new ListTag();
        tracks.forEach((key, sections) -> {
            var layout = new CompoundTag();
            layout.putUUID("Computer", key.computer());
            layout.putUUID("Route", key.route());
            // Sections with one start and one end keep the string list that older versions read. A layout with
            // several platforms at an end also stores every section, in order, as records. NBT lists are
            // homogeneous, so the two formats cannot share a list.
            var options = new ListTag();
            var records = new ListTag();
            boolean multiple = sections.stream().anyMatch(DispatchTracks.Section::multiple);
            for (var section : sections) {
                var data = section.savedJson();
                var entries = data.remove("pairs") instanceof JsonArray array ? array : new JsonArray();
                if (!section.multiple()) {
                    options.add(StringTag.valueOf(data.toString()));
                }
                if (multiple) {
                    // Keep each pair in a separate NBT string so long switchback routes cannot exceed UTF's size limit.
                    var record = new CompoundTag();
                    var pairs = new ListTag();
                    entries.forEach(pair -> pairs.add(StringTag.valueOf(pair.toString())));
                    record.put("Pairs", pairs);
                    record.putString("Section", data.toString());
                    records.add(record);
                }
            }
            layout.put("Sections", options);
            if (multiple) {
                layout.put("SectionRecords", records);
            }
            layouts.add(layout);
        });
        root.put("TrackLayouts", layouts);
        var rules = new ListTag();
        platformRules.forEach((key, ranks) -> {
            if (!ranks.isEmpty()) {
                var entry = new CompoundTag();
                entry.putUUID("Computer", key.computer());
                entry.putUUID("Route", key.route());
                var platforms = new ListTag();
                ranks.forEach((station, rank) -> {
                    var platform = new CompoundTag();
                    platform.putUUID("Station", station);
                    platform.putInt("Rank", rank);
                    platforms.add(platform);
                });
                entry.put("Platforms", platforms);
                rules.add(entry);
            }
        });
        root.put("PlatformRules", rules);
        var revisions = new ListTag();
        lineRevisions.forEach((key, value) -> {
            var tag = new CompoundTag();
            tag.putUUID("Computer", key.computer());
            tag.putUUID("Route", key.route());
            tag.putLong("Revision", value);
            revisions.add(tag);
        });
        root.put("LineRevisions", revisions);
        return root;
    }
}
