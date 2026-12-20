package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import de.mrjulsen.crn.api.core.RailwayBackendApi;
import de.mrjulsen.crn.api.core.snapshot.TrainSnapshot;
import de.mrjulsen.crn.data.schedule.instruction.PrioritizedDestinationInstruction;
import net.createtraincontrol.train.TrainMascon;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

public final class RailServices {
    /** {@code ledColor}: the type's colour on three-colour LED boards, -1 to take it from {@code color}. */
    public record Sign(UUID id, String name, String shortName, int color, int ledColor, String destination, String section,
                       int departures, int target, int period, boolean unresolved, String pending, String singleTrack) { }
    private record Trip(RailServiceConfig.Pattern pattern, Schedule schedule, List<Integer> indices) {
        int at(int entry) { return indices.indexOf(entry); }
        int following(int entry) {
            for (int i = 0; i < indices.size(); i++) {
                if (indices.get(i) >= entry) {
                    return i;
                }
            }
            return pattern.cyclic() ? 0 : -1;
        }
        int before(int next) { return next > 0 ? next - 1 : pattern.cyclic() ? indices.size() - 1 : -1; }
    }
    private record Sample(Trip trip, RailSectionGraph.Ends ends, UUID station, int call, int activeLeg,
                          String section, boolean operating, Set<String> expressPaths, Set<String> measuredSections) { }
    private record Crossing(UUID train, long tick) { }
    private record Pass(UUID express, String through, long deadline, boolean entered) { }
    private record Gate(UUID train, UUID station, Schedule schedule, int entry, long arrived, long tick) {
        boolean sameDeparture(Gate other) {
            return train.equals(other.train()) && java.util.Objects.equals(station, other.station()) && schedule == other.schedule()
                && entry == other.entry() && arrived == other.arrived();
        }
    }
    private record ScheduleSwitch(Schedule schedule, String pattern, UUID station) { }
    private record Pending(RailServiceData.Request request, RailServiceData.Template template, RailServiceConfig.Pattern pattern) { }
    private record State(RailServiceConfig config, Map<String, RailSectionGraph.Path> paths,
                         Map<UUID, Trip> trips, Map<UUID, Pending> pending, Map<UUID, GlobalStation> stations) { }

    private static final State EMPTY = new State(RailServiceConfig.EMPTY, Map.of(), Map.of(), Map.of(), Map.of());
    private static volatile State state = EMPTY;
    private static volatile Map<UUID, Sign> display = Map.of();
    private static volatile Map<UUID, UUID> controllers = Map.of();
    private static volatile Map<UUID, Schedule> readySwitches = Map.of();
    private static final Map<UUID, Sample> samples = new ConcurrentHashMap<>();
    private static final Map<String, List<Crossing>> crossings = new ConcurrentHashMap<>();
    private static final Map<String, Gate> releases = new ConcurrentHashMap<>();
    private static final Map<UUID, Pass> overtakes = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> completedWaits = new ConcurrentHashMap<>();
    private static final Map<UUID, RailServiceData.Request> applied = new ConcurrentHashMap<>();
    private static final Map<UUID, ScheduleSwitch> scheduleSwitches = new ConcurrentHashMap<>();
    private static final SingleTrackDispatch singleTrack = new SingleTrackDispatch();
    private static SingleTrackDispatch.Plan singleTrackPlan;
    private static String source;
    private static RailServiceConfig configuration = RailServiceConfig.EMPTY;

    private RailServices() { }

    static void clear() {
        source = null;
        configuration = RailServiceConfig.EMPTY;
        state = EMPTY;
        display = Map.of();
        controllers = Map.of();
        readySwitches = Map.of();
        samples.clear();
        crossings.clear();
        releases.clear();
        overtakes.clear();
        completedWaits.clear();
        applied.clear();
        scheduleSwitches.clear();
        singleTrack.clear();
        RailDiagram.clear();
        singleTrackPlan = null;
    }

    /** The colour of the route used when departing this schedule entry. */
    public static Integer outgoingColor(Train train, int entry) {
        Integer managed = DispatchPlans.outgoingColor(train, entry);
        if (managed != null) {
            return managed;
        }
        State snapshot = state;
        Trip trip = snapshot.trips().get(train.id);
        if (trip == null || trip.schedule() != train.runtime.schedule) {
            return null;
        }
        int call = trip.at(entry);
        if (call < 0 || (!trip.pattern().cyclic() && call == trip.pattern().calls().size() - 1)) {
            return null;
        }
        var route = snapshot.config().routes().get(trip.pattern().calls().get(call).route());
        return route == null ? null : route.color();
    }

    public static Sign sign(UUID train) { return DispatchPlans.sign(train, -1, display.get(train)); }

    public static Sign upcoming(UUID train, int entry, UUID category, UUID group) {
        try {
            State s = state;
            Trip trip = train == null ? null : s.trips().get(train);
            int call = trip == null ? -1 : trip.at(entry);
            if (call >= 0) {
                return DispatchPlans.sign(train, entry, description(s, train, trip, call, "", null, category, group, false));
            }
            return DispatchPlans.sign(train, entry, category(s.config(), category, group));
        } catch (RuntimeException ignored) {
            // Configured service metadata is optional for each LCD and board entry.
            return null;
        }
    }

    static RailServiceConfig signConfiguration() {
        return configuration;
    }

    static List<LineDispatch.Route> routes() {
        return state.config().routes().values().stream().map(route -> new LineDispatch.Route(route.id(), route.name(), route.color())).toList();
    }

    private static RailServiceConfig.Route route(State state, UUID id) {
        if (id == null) {
            return null;
        }
        return state.config().routes().values().stream().filter(route -> route.id().equals(id)).findFirst().orElse(null);
    }

    static boolean physical(UUID id) { return route(state, id) != null; }
    static boolean managed(UUID train) { return state.trips().containsKey(train); }

    static boolean mayControl(UUID train, UUID route) {
        return route.equals(controllers.get(train));
    }

    static boolean belongs(UUID train, UUID routeId) {
        State s = state;
        Trip trip = s.trips().get(train);
        var route = route(s, routeId);
        if (trip == null || route == null) {
            return false;
        }
        var sample = samples.get(train);
        if (sample != null && sample.trip() == trip) {
            var path = sample.section().isEmpty() ? null : s.paths().get(sample.section());
            if (path != null && usesSection(s.config(), route.key(), sample.section())) {
                return true;
            }
        }
        return trip.pattern().calls().stream().anyMatch(call -> call.route().equals(route.key()));
    }

    private static boolean usesSection(RailServiceConfig cfg, String route, String key) {
        var section = cfg.sections().get(key);
        return section != null && (section.route().equals(route) || cfg.patterns().values().stream().flatMap(p -> p.calls().stream())
            .anyMatch(call -> call.route().equals(route) && call.sections().contains(key)));
    }

    static void update(MinecraftServer server, long tick) {
        RailServiceData saved = RailServiceData.get(server);
        State previous = state;
        boolean changed = !saved.configuration.equals(source);
        if (changed) {
            configuration = RailServiceConfig.read(saved.configuration);
        }
        if (!RailwayBackendApi.isActive()) {
            return;
        }
        if (configuration.routes().isEmpty()) {
            if (changed || previous != EMPTY) {
                clear();
                source = saved.configuration;
            }
            singleTrack.refresh(DispatchTracks.singlePlan(), tick);
            return;
        }
        boolean refresh = changed || tick % 40 == 0 || previous == EMPTY;
        var paths = previous.paths();
        var stations = previous.stations();
        if (refresh) {
            if (changed || previous == EMPTY || tick % 200 == 0 && paths.size() < configuration.sections().size()
                    || paths.values().stream().anyMatch(path -> !path.live())) {
                paths = RailSectionGraph.resolve(configuration.sections().values());
            }
            stations = stationIndex();
        }
        if (refresh || singleTrackPlan == null) {
            singleTrackPlan = SingleTrackDispatch.resolve(configuration, paths, stations);
        }
        if (!singleTrack.refresh(SingleTrackDispatch.combined(singleTrackPlan, DispatchTracks.singlePlan()), tick)) {
            return;
        }
        var trips = refresh || previous.trips().keySet().stream().anyMatch(id -> {
            Train train = Create.RAILWAYS.trains.get(id);
            return train == null || train.runtime.schedule != previous.trips().get(id).schedule();
        }) ? buildTrips(saved, stations, previous.trips()) : previous.trips();
        Map<UUID, Pending> pending = buildPending(saved);
        applied.entrySet().removeIf(entry -> !entry.getValue().equals(saved.requests.get(entry.getKey())));
        var next = new State(configuration, paths, trips, pending, stations);
        var signs = new HashMap<UUID, Sign>();
        var ownership = new HashMap<UUID, UUID>();
        var ready = new HashMap<UUID, Schedule>();
        for (var item : trips.entrySet()) {
            UUID id = item.getKey();
            Trip trip = item.getValue();
            var observed = samples.get(id);
            var live = RailwayBackendApi.getTrain(id).orElse(null);
            if (observed == null || observed.trip() != trip || tick - observed.ends().tick() > 20) {
                UUID priorRoute = controllers.get(id);
                var train = Create.RAILWAYS.trains.get(id);
                if (train != null && train.currentStation != null && route(next, priorRoute) != null) {
                    ownership.put(id, priorRoute);
                }
                continue;
            }
            if (live == null || observed.activeLeg() < 0) {
                continue;
            }
            var transition = scheduleSwitches.get(id);
            if (transition != null && transition.schedule() == trip.schedule() && observed.station() != null) {
                ready.put(id, trip.schedule());
            }
            var call = trip.pattern().calls().get(observed.activeLeg());
            var scope = configuration.routes().get(call.route());
            var section = configuration.sections().get(observed.section());
            if (observed.station() == null && section != null && !section.route().isEmpty()) {
                scope = configuration.routes().get(section.route());
            }
            boolean valid = validLeg(next, call);
            if (observed.operating() && (valid && !observed.section().isEmpty()
                    || observed.station() != null && (valid || singleTrack.applies(call.sections())))) {
                ownership.put(id, scope.id());
            }
            signs.put(id, description(next, id, trip, observed.activeLeg(), observed.section(), pending.get(id), live.category().id(), live.line().id(),
                observed.station() == null && observed.section().isEmpty() || !valid));
        }
        if (changed) {
            crossings.clear();
            releases.clear();
            overtakes.clear();
            completedWaits.clear();
            source = saved.configuration;
        }
        state = next;
        display = Map.copyOf(signs);
        controllers = Map.copyOf(ownership);
        readySwitches = Map.copyOf(ready);
        if (refresh) {
            samples.keySet().removeIf(id -> !trips.containsKey(id));
            completedWaits.keySet().removeIf(id -> !trips.containsKey(id));
            crossings.replaceAll((section, entries) -> entries.stream().filter(entry -> tick - entry.tick() <= 72_000).toList());
        }
    }

    private static boolean validLeg(State s, RailServiceConfig.Call call) {
        return connected(s.paths(), call.sections());
    }

    static boolean connected(Map<String, RailSectionGraph.Path> paths, List<String> sections) {
        RailSectionGraph.Path before = null;
        for (String key : sections) {
            var path = paths.get(key);
            if (path == null || before != null && !RailSectionGraph.joins(before, path)) {
                return false;
            }
            before = path;
        }
        return before != null;
    }

    static Map<UUID, GlobalStation> stationIndex() {
        var stations = new HashMap<UUID, GlobalStation>();
        Create.RAILWAYS.trackNetworks.values().forEach(graph -> graph.getPoints(EdgePointType.STATION)
            .forEach(station -> stations.put(station.id, station)));
        return Map.copyOf(stations);
    }

    private static Map<UUID, Trip> buildTrips(RailServiceData saved, Map<UUID, GlobalStation> stations, Map<UUID, Trip> known) {
        boolean removed = saved.assignments.keySet().removeIf(id -> !Create.RAILWAYS.trains.containsKey(id));
        removed |= saved.requests.keySet().removeIf(id -> !Create.RAILWAYS.trains.containsKey(id));
        if (removed) {
            saved.setDirty();
        }
        var candidates = new HashSet<>(configuration.trains().keySet());
        candidates.addAll(scheduleSwitches.keySet());
        candidates.addAll(saved.assignments.keySet());
        candidates.addAll(saved.requests.keySet());
        for (var route : configuration.routes().values()) {
            for (var group : route.groups()) {
                RailwayBackendApi.getLine(group).ifPresent(line -> candidates.addAll(line.trainIds().stream().sorted().limit(256).toList()));
            }
        }
        Create.RAILWAYS.trains.values().stream().filter(train -> marked(train.runtime.schedule) != null
                || DispatchPlans.route(train.id) != null && DispatchPlans.follows(train.runtime.schedule)).limit(256)
            .forEach(train -> candidates.add(train.id));
        Map<UUID, Trip> result = new HashMap<>();
        for (var id : candidates.stream().sorted().limit(512).toList()) {
            Train train = Create.RAILWAYS.trains.get(id);
            if (train == null || train.runtime.schedule == null) {
                continue;
            }
            var schedule = train.runtime.schedule;
            var managed = DispatchPlans.assignedPlan(id);
            if (managed != null && !managed.outgoing().isEmpty() && DispatchPlans.follows(schedule)) {
                continue;
            }
            String stored = saved.assignments.get(id);
            var transition = scheduleSwitches.get(id);
            String enforced = transition != null && transition.schedule() == schedule ? transition.pattern() : null;
            Trip matched = matching(enforced, schedule, stations);
            Trip markedTrip = matching(marked(schedule), schedule, stations);
            if (matched == null) {
                if (stored != null && markedTrip != null && !stored.equals(markedTrip.pattern().key())) {
                    matched = markedTrip;
                    saved.assignments.remove(id);
                    saved.setDirty();
                } else {
                    matched = matching(stored, schedule, stations);
                    if (stored != null && matched == null && stationsKnown(stored, stations)) {
                        saved.assignments.remove(id);
                        saved.setDirty();
                    }
                }
            }
            if (matched == null) {
                matched = matching(configuration.trains().get(id), schedule, stations);
            }
            if (matched == null) {
                matched = markedTrip;
            }
            var dispatchedRoute = DispatchPlans.route(id);
            if (matched == null && dispatchedRoute != null && DispatchPlans.follows(schedule)) {
                var matches = configuration.patterns().values().stream().filter(pattern -> pattern.calls().stream()
                    .anyMatch(call -> configuration.routes().get(call.route()).id().equals(dispatchedRoute)))
                    .map(pattern -> matching(pattern.key(), schedule, stations)).filter(java.util.Objects::nonNull).limit(2).toList();
                if (matches.size() == 1) {
                    matched = matches.getFirst();
                }
            }
            if (matched == null) {
                var snapshot = RailwayBackendApi.getTrain(id).orElse(null);
                UUID group = snapshot == null ? null : snapshot.line().id();
                if (group != null) {
                    var matches = configuration.patterns().values().stream().filter(pattern -> pattern.calls().stream().anyMatch(call ->
                        configuration.routes().get(call.route()).groups().contains(group)))
                        .map(pattern -> matching(pattern.key(), schedule, stations)).filter(java.util.Objects::nonNull).limit(2).toList();
                    if (matches.size() == 1) {
                        matched = matches.getFirst();
                    }
                }
            }
            var pattern = matched == null ? null : matched.pattern();
            var indices = matched == null ? null : matched.indices();
            if (indices != null) {
                var old = known.get(id);
                result.put(id, old != null && old.pattern() == pattern && old.schedule() == schedule && old.indices().equals(indices)
                    ? old : new Trip(pattern, schedule, indices));
            }
        }
        return Map.copyOf(result);
    }

    private static Trip matching(String key, Schedule schedule, Map<UUID, GlobalStation> stations) {
        var pattern = key == null ? null : configuration.patterns().get(key);
        var indices = pattern == null ? null : match(pattern, schedule, stations);
        return indices == null ? null : new Trip(pattern, schedule, indices);
    }

    private static boolean stationsKnown(String key, Map<UUID, GlobalStation> stations) {
        var pattern = configuration.patterns().get(key);
        return pattern == null || pattern.calls().stream().allMatch(call -> stations.containsKey(call.station())
            && call.platforms().stream().allMatch(stations::containsKey));
    }

    private static String marked(Schedule schedule) {
        if (schedule != null) {
            for (var entry : schedule.entries) {
                if (entry.instruction instanceof RailServiceInstruction service) {
                    return service.pattern();
                }
            }
        }
        return null;
    }

    static List<Integer> match(RailServiceConfig.Pattern pattern, Schedule schedule, Map<UUID, GlobalStation> stations) {
        if (pattern.cyclic() != schedule.cyclic || schedule.entries.size() > 128) {
            return null;
        }
        var entries = new ArrayList<Integer>();
        for (int i = 0; i < schedule.entries.size(); i++) {
            var instruction = schedule.entries.get(i).instruction;
            if (instruction instanceof DestinationInstruction destination) {
                if (entries.size() >= pattern.calls().size()) {
                    return null;
                }
                var call = pattern.calls().get(entries.size());
                if (destination.getData().hasUUID(DispatchPlans.STATION)) {
                    if (!call.uses(destination.getData().getUUID(DispatchPlans.STATION))) {
                        return null;
                    }
                    entries.add(i);
                    continue;
                }
                var station = stations.get(call.station());
                if (station == null || !allows(destination, station.name)) {
                    return null;
                }
                for (UUID alternate : call.platforms()) {
                    var platform = stations.get(alternate);
                    if (platform == null || !allows(destination, platform.name)) {
                        return null;
                    }
                }
                entries.add(i);
            } else if (instruction.supportsConditions()) {
                return null;
            }
        }
        return entries.size() == pattern.calls().size() ? List.copyOf(entries) : null;
    }

    private static boolean allows(DestinationInstruction input, String station) {
        if (input instanceof PrioritizedDestinationInstruction prioritized) {
            return prioritized.getFilters().stream().anyMatch(filter ->
                station.matches(net.createmod.catnip.data.Glob.toRegexPattern(filter, "")));
        }
        return station.matches(input.getFilterForRegex());
    }

    private static Map<UUID, Pending> buildPending(RailServiceData saved) {
        var pending = new HashMap<UUID, Pending>();
        boolean removed = saved.requests.entrySet().removeIf(entry -> {
            var request = entry.getValue();
            var train = Create.RAILWAYS.trains.get(entry.getKey());
            var template = saved.templates.get(request.pattern());
            var pattern = configuration.patterns().get(request.pattern());
            if (train == null || !request.operator() && !request.player().equals(train.owner) || template == null || pattern == null
                    || !template.station().equals(request.station()) || !pattern.calls().getFirst().uses(request.station())) {
                return true;
            }
            pending.put(entry.getKey(), new Pending(request, template, pattern));
            return false;
        });
        if (removed) {
            saved.setDirty();
        }
        return Map.copyOf(pending);
    }

    private static Sign category(RailServiceConfig config, UUID category, UUID group) {
        if (category == null || group == null) {
            return null;
        }
        var route = config.routes().values().stream().filter(line -> line.groups().contains(group)).findFirst().orElse(null);
        var service = route == null ? null : config.services().get(route.categories().getOrDefault(category, ""));
        return service == null ? null : new Sign(service.id(), service.name(), service.shortName(), service.color(), -1, "", "", 0, 0, 0, false, "", "");
    }

    private static Sign description(State s, UUID train, Trip trip, int callIndex, String sectionId, Pending pending, UUID category, UUID group,
                                    boolean unresolved) {
        var call = trip.pattern().calls().get(callIndex);
        var service = s.config().services().get(call.service());
        var legacy = service == null ? category(s.config(), category, group) : null;
        var station = s.stations().get(call.destination());
        var section = s.config().sections().get(sectionId);
        if (section == null && !call.sections().isEmpty()) {
            section = s.config().sections().get(call.sections().getFirst());
        }
        int measured = section == null ? 0 : sectionDepartures(section, lastTick);
        String single = singleTrack.status(train, call.sections()).label;
        return new Sign(service == null ? legacy == null ? null : legacy.id() : service.id(),
            service == null ? legacy == null ? "" : legacy.name() : service.name(),
            service == null ? legacy == null ? "" : legacy.shortName() : service.shortName(),
            service == null ? legacy == null ? 0 : legacy.color() : service.color(), -1, station == null ? "" : station.name,
            section == null ? "" : section.name(), measured, section == null ? 0 : section.departures(), section == null ? 0 : section.period(),
            unresolved || section != null && !s.paths().containsKey(section.key()), pending == null ? "" : pending.pattern().name(), single);
    }

    private static volatile long lastTick;

    static void tickTime(long tick) { lastTick = tick; }

    static int sectionDepartures(String key, long tick) {
        var section = state.config().sections().get(key);
        return section == null ? 0 : sectionDepartures(section, tick);
    }

    private static int sectionDepartures(RailServiceConfig.Section section, long tick) {
        if (section.departures() == 0) {
            return 0;
        }
        long earliest = tick - section.period() * 20L;
        return (int) crossings.getOrDefault(section.key(), List.of()).stream().filter(pass -> pass.tick() > earliest && pass.tick() <= tick).count();
    }

    static List<String> patterns(UUID routeId) {
        var route = route(state, routeId);
        return route == null ? List.of() : state.config().patterns().values().stream()
            .filter(pattern -> pattern.calls().stream().anyMatch(call -> call.route().equals(route.key())))
            .map(RailServiceConfig.Pattern::key).toList();
    }

    static List<LineDispatch.Call> emptyCalls(String key) {
        var pattern = state.config().patterns().get(key);
        if (pattern == null) {
            return List.of();
        }
        var calls = new ArrayList<LineDispatch.Call>();
        for (int i = 0; i < pattern.calls().size(); i++) {
            var station = state.stations().get(pattern.calls().get(i).station());
            if (station == null) {
                return List.of();
            }
            String call = pattern.key() + "/" + i;
            calls.add(new LineDispatch.Call(-1, call, call, call, station.name, station.name,
                LineDispatch.UNKNOWN, LineDispatch.UNKNOWN, 0, LineDispatch.UNKNOWN));
        }
        return List.copyOf(calls);
    }

    static List<LineDispatch.Member> members(UUID route) {
        return state.trips().keySet().stream().filter(train -> belongs(train, route)).sorted().limit(LineDispatch.MAX_TRAINS)
            .map(RailwayBackendApi::getTrain).flatMap(java.util.Optional::stream).map(RailServices::member).toList();
    }

    private static LineDispatch.Member member(TrainSnapshot train) {
        State snapshot = state;
        Trip trip = snapshot.trips().get(train.trainId());
        if (trip == null) {
            return new LineDispatch.Member(train, List.of(), null, null, "");
        }
        var calls = new ArrayList<LineDispatch.Call>();
        var journey = RailwayBackendApi.getJourney(train.trainId()).orElse(null);
        for (int i = 0; i < trip.indices().size(); i++) {
            var spec = trip.pattern().calls().get(i);
            int entry = trip.indices().get(i);
            var station = snapshot.stations().get(spec.station());
            var timing = journey == null ? null : journey.stops().stream().filter(stop -> stop.entryIndex() == entry).findFirst().orElse(null);
            long departure = timing != null && timing.realtime().isKnown() ? timing.realtime().departure() : LineDispatch.UNKNOWN;
            long arrival = timing != null && timing.realtime().isKnown() ? timing.realtime().arrival() : LineDispatch.UNKNOWN;
            long delay = arrival != LineDispatch.UNKNOWN && timing.scheduled().isKnown() ? arrival - timing.scheduled().arrival() : LineDispatch.UNKNOWN;
            String key = trip.pattern().key() + "/" + i;
            calls.add(new LineDispatch.Call(entry, key, key, key, station == null ? "" : station.name,
                timing != null && timing.station().isKnown() ? timing.station().displayName() : station == null ? "" : station.name,
                departure, arrival, timing == null ? 0 : timing.legDurationTicks(), delay));
        }
        var sample = samples.get(train.trainId());
        boolean currentSample = sample != null && sample.trip() == trip;
        int index = currentSample ? sample.call() : -1;
        int next = currentSample && sample.activeLeg() >= 0 ? sample.activeLeg() + 1 : -1;
        if (next == calls.size() && trip.pattern().cyclic()) {
            next = 0;
        }
        return new LineDispatch.Member(train, List.copyOf(calls), index < 0 || index >= calls.size() ? null : calls.get(index),
            next < 0 || next >= calls.size() ? null : calls.get(next), trip.pattern().key());
    }

    static float project(UUID train, String shownPattern) {
        var sample = samples.get(train);
        var pattern = state.config().patterns().get(shownPattern);
        if (sample == null || pattern == null) {
            return DispatchPanel.OFF_MAP;
        }
        if (sample.call() >= 0 && sample.trip().pattern().equals(pattern)) {
            return sample.call();
        }
        int match = -1;
        float position = DispatchPanel.OFF_MAP;
        for (int i = 0; i < pattern.calls().size(); i++) {
            var call = pattern.calls().get(i);
            if (sample.station() != null && call.uses(sample.station())) {
                if (match >= 0) {
                    return DispatchPanel.OFF_MAP;
                }
                match = i;
                position = i;
            } else if (sample.station() == null && call.sections().contains(sample.section())) {
                if (match >= 0) {
                    return DispatchPanel.OFF_MAP;
                }
                var offset = pathProgress(state, call, sample.ends());
                if (offset.progress() >= 0) {
                    match = i;
                    position = i + (float) offset.progress();
                }
            }
        }
        return position;
    }

    private record PathProgress(String section, double progress) { }

    private static PathProgress pathProgress(State s, RailServiceConfig.Call call, RailSectionGraph.Ends ends) {
        double distance = 0;
        double location = -1;
        String section = "";
        for (var key : call.sections()) {
            var path = s.paths().get(key);
            if (path == null) {
                continue;
            }
            double part = path.progress(ends.head());
            if (part >= 0 && location < 0) {
                section = key;
                location = distance + part * path.length();
            }
            distance += path.length();
        }
        return new PathProgress(section, location >= 0 && distance > 0 ? location / distance : -1);
    }

    static void observe(Train train, long tick) {
        State s = state;
        Trip trip = s.trips().get(train.id);
        if (trip == null || trip.schedule() != train.runtime.schedule) {
            return;
        }
        var prior = samples.get(train.id);
        if (prior != null && prior.trip() == trip && prior.ends().tick() == tick) {
            return;
        }
        var ends = RailSectionGraph.train(train, tick);
        var current = train.getCurrentStation();
        int following = trip.following(train.runtime.currentEntry);
        int leg = trip.before(following);
        int callIndex = -1;
        if (current != null) {
            int arrived = train.runtime.state == ScheduleRuntime.State.POST_TRANSIT ? trip.at(train.runtime.currentEntry) : leg;
            if (arrived >= 0 && trip.pattern().calls().get(arrived).uses(current.id)) {
                callIndex = arrived;
                leg = arrived;
            } else if (following >= 0 && trip.pattern().calls().get(following).uses(current.id)) {
                callIndex = following;
                leg = following;
            } else {
                leg = -1;
            }
        }
        String section = "";
        Set<String> measuredSections = current == null && prior != null && prior.trip() == trip && prior.activeLeg() == leg
            ? prior.measuredSections() : Set.of();
        var expressPaths = new HashSet<String>();
        boolean operational = !train.derailed && !train.manualTick && TrainMascon.session(train) == null && !train.runtime.paused;
        if (leg >= 0) {
            var call = trip.pattern().calls().get(leg);
            var measured = pathProgress(s, call, ends);
            section = measured.section();
            if (operational && current == null && !section.isEmpty()) {
                for (var rule : s.config().refuges()) {
                    var through = s.paths().get(rule.through());
                    var exit = s.paths().get(rule.exit());
                    var approach = s.paths().get(rule.approach());
                    if (rule.express().equals(call.service()) && call.sections().containsAll(List.of(rule.through(), rule.exit()))
                            && approach != null && through != null && exit != null
                            && (approach.progress(ends.head()) >= 0 || through.progress(ends.head()) >= 0)
                            && RailSectionGraph.follows(train, ends.head(), through, exit, approach)) {
                        expressPaths.add(rule.through());
                    }
                }
            }
            var kind = s.config().services().get(call.service());
            if (!section.isEmpty() && current == null && operational && (kind == null || kind.passenger())
                    && prior != null && prior.trip() == trip && (prior.station() != null || !section.equals(prior.section()))
                    && s.config().sections().get(section).departures() > 0 && !measuredSections.contains(section)) {
                recordCrossing(section, train.id, tick);
                var next = new HashSet<>(measuredSections);
                next.add(section);
                measuredSections = Set.copyOf(next);
            }
        }
        var sample = new Sample(trip, ends, current == null ? null : current.id, callIndex, leg, section, operational,
            Set.copyOf(expressPaths), measuredSections);
        samples.put(train.id, sample);
        if (current == null) {
            overtakes.remove(train.id);
            completedWaits.remove(train.id);
        }
    }

    private static void recordCrossing(String section, UUID train, long tick) {
        crossings.compute(section, (key, entries) -> {
            var values = entries == null ? new ArrayList<Crossing>() : new ArrayList<>(entries);
            if (values.size() >= 512) {
                values.removeFirst();
            }
            values.add(new Crossing(train, tick));
            return List.copyOf(values);
        });
    }

    static int interval(UUID train, int fallback) {
        var service = service(train);
        return service == null || service.interval() == 0 ? fallback : service.interval();
    }

    static int dwell(UUID train, int fallback) {
        var service = service(train);
        return service == null ? fallback : Math.max(fallback, service.dwell());
    }

    private static RailServiceConfig.Service service(UUID train) {
        State snapshot = state;
        var sample = samples.get(train);
        return sample == null || sample.trip() != snapshot.trips().get(train) || sample.activeLeg() < 0 ? null
            : snapshot.config().services().get(sample.trip().pattern().calls().get(sample.activeLeg()).service());
    }

    /** Whether a standing train waits to leave; a departure forced from the operation panel waits only for a free single line. */
    static boolean hold(Train train, ServerLevel level, long arrived, boolean forced) {
        State s = state;
        var sample = samples.get(train.id);
        if (sample == null || sample.station() == null || !sample.operating() || sample.activeLeg() < 0
                || s.trips().get(train.id) != sample.trip() || level.getGameTime() - sample.ends().tick() > 5) {
            return false;
        }
        var pattern = sample.trip().pattern();
        var call = pattern.calls().get(sample.activeLeg());
        int next = sample.activeLeg() + 1;
        var receiving = next < pattern.calls().size() ? pattern.calls().get(next) : pattern.cyclic() ? pattern.calls().getFirst() : null;
        long tick = level.getGameTime();
        if (!validLeg(s, call)) {
            return singleTrack.hold(train, call.sections(), receiving, false, tick);
        }
        if (forced) {
            return singleTrack.hold(train, call.sections(), receiving, true, tick);
        }
        var kind = s.config().services().get(call.service());
        if (!DispatchPlans.forecastsOvertakes(train) && waitForExpress(s, train.id, sample, call.service(), tick)) {
            return true;
        }
        BooleanSupplier otherHold = () -> singleTrack.hold(train, call.sections(), receiving, true, tick);
        if (kind == null || kind.passenger()) {
            for (String key : call.sections()) {
                var section = s.config().sections().get(key);
                if (section.departures() > 0) {
                    return departureGate(section, train, pattern.key(), arrived, tick, otherHold);
                }
            }
        }
        return otherHold.getAsBoolean();
    }

    static boolean authoredHold(Train train, List<String> sections, UUID receiver, long tick) {
        var destination = new RailServiceConfig.Call(receiver, List.of(), "", "", null, List.of(), false);
        return singleTrack.hold(train, sections, destination, true, tick);
    }

    static String authoredStatus(UUID train, List<String> sections) {
        return singleTrack.status(train, sections).label;
    }

    static boolean departureGate(RailServiceConfig.Section section, Train train, String pattern, long arrived, long tick, BooleanSupplier otherHold) {
        var attempt = new Gate(train.id, train.currentStation, train.runtime.schedule, train.runtime.currentEntry, arrived, tick);
        var held = new java.util.concurrent.atomic.AtomicBoolean();
        releases.compute(section.key(), (key, gate) -> {
            boolean retry = gate != null && gate.sameDeparture(attempt);
            if (!retry && (gate != null && tick - gate.tick() < section.interval() || !inDepartureSlot(section, pattern, tick))
                    || otherHold.getAsBoolean()) {
                held.set(true);
                return gate;
            }
            return retry ? gate : attempt;
        });
        return held.get();
    }

    static boolean inDepartureSlot(RailServiceConfig.Section section, String pattern, long tick) {
        if (!section.order().contains(pattern)) {
            return true;
        }
        long cycle = section.period() * 20L;
        int slot = (int) (Math.floorMod(tick, cycle) * section.departures() / cycle);
        return section.order().get(slot).equals(pattern);
    }

    private static boolean waitForExpress(State s, UUID local, Sample sample, String kind, long tick) {
        if (completedWaits.containsKey(local)) {
            return false;
        }
        for (var rule : s.config().refuges()) {
            var refuge = s.paths().get(rule.platform());
            var approach = s.paths().get(rule.approach());
            var through = s.paths().get(rule.through());
            var exit = s.paths().get(rule.exit());
            if (!rule.local().equals(kind) || refuge == null || approach == null || through == null || exit == null
                    || !refuge.contains(sample.ends())) {
                continue;
            }
            Pass waiting = overtakes.get(local);
            if (waiting != null && !rule.through().equals(waiting.through())) {
                continue;
            }
            if (waiting == null) {
                var candidate = samples.entrySet().stream().filter(entry -> !entry.getKey().equals(local)).filter(entry -> {
                    var express = entry.getValue();
                    if (!express.operating() || express.activeLeg() < 0 || tick - express.ends().tick() > 10) {
                        return false;
                    }
                    var leg = express.trip().pattern().calls().get(express.activeLeg());
                    return rule.express().equals(leg.service()) && express.expressPaths().contains(rule.through());
                }).min(Comparator.comparing(Map.Entry::getKey)).orElse(null);
                if (candidate == null) {
                    continue;
                }
                waiting = new Pass(candidate.getKey(), rule.through(), tick + rule.timeout() * 20L, false);
                overtakes.put(local, waiting);
            }
            var express = samples.get(waiting.express());
            if (tick >= waiting.deadline() || express == null || !express.operating() || tick - express.ends().tick() > 20) {
                finishWait(local, tick);
                return false;
            }
            boolean headOnExit = exit.progress(express.ends().head()) >= 0;
            boolean entered = waiting.entered() || headOnExit || through.progress(express.ends().head()) >= 0;
            boolean tailInConflict = approach.progress(express.ends().tail()) >= 0 || through.progress(express.ends().tail()) >= 0;
            if (exit.progress(express.ends().tail()) >= 0 || !express.expressPaths().contains(rule.through()) && !headOnExit
                    && !(entered && tailInConflict)) {
                finishWait(local, tick);
                return false;
            }
            if (entered && !waiting.entered()) {
                overtakes.put(local, new Pass(waiting.express(), waiting.through(), waiting.deadline(), true));
            }
            return true;
        }
        return false;
    }

    private static void finishWait(UUID train, long tick) {
        overtakes.remove(train);
        completedWaits.put(train, tick);
    }

    static boolean canChangeSchedule(Train train, RailServiceData.Request request) {
        var station = train.getCurrentStation();
        return station != null && station.id.equals(request.station()) && train.navigation.destination == null
            && train.runtime.schedule != null && !train.runtime.paused && train.runtime.state == ScheduleRuntime.State.PRE_TRANSIT
            && train.navigation.waitingForSignal == null && !train.manualTick && !train.derailed && TrainMascon.session(train) == null
            && Math.abs(train.speed) <= .0001 && (request.operator() || request.player().equals(train.owner));
    }

    static boolean changeDestination(Train train, ServerLevel level) {
        if (DispatchPlans.route(train.id) != null) {
            return false;
        }
        State s = state;
        var pending = s.pending().get(train.id);
        if (pending == null || !canChangeSchedule(train, pending.request()) || train.carriages.isEmpty()) {
            return false;
        }
        if ((!train.hasForwardConductor() && !train.hasBackwardConductor())
                || pending.pattern().calls().stream().anyMatch(RailServiceConfig.Call::turnback)
                    && (!train.doubleEnded || !train.hasForwardConductor() || !train.hasBackwardConductor())) {
            return false;
        }
        var following = s.stations().get(pending.pattern().calls().get(1).station());
        if (following == null || train.graph == null || train.graph.getPoint(EdgePointType.STATION, following.id) != following
                || !validLeg(s, pending.pattern().calls().getFirst()) || train.navigation.findPathTo(following, Double.MAX_VALUE) == null) {
            return false;
        }
        var schedule = Schedule.fromTag(level.registryAccess(), pending.template().schedule().copy());
        if (match(pending.pattern(), schedule, s.stations()) == null || applied.putIfAbsent(train.id, pending.request()) != null) {
            return false;
        }
        schedule.entries.stream().filter(entry -> entry.instruction instanceof RailServiceInstruction).findFirst()
            .ifPresent(entry -> entry.instruction.getData().putString("Text", pending.pattern().key()));
        scheduleSwitches.put(train.id, new ScheduleSwitch(schedule, pending.pattern().key(), pending.request().station()));
        // The replacement uses the installed schedule slot. Create keeps tracking and owns the next navigation.
        train.runtime.setSchedule(schedule, train.runtime.isAutoSchedule);
        level.getServer().execute(() -> {
            var saved = RailServiceData.get(level.getServer());
            if (train.runtime.schedule == schedule) {
                saved.assignments.put(train.id, pending.pattern().key());
                saved.requests.remove(train.id, pending.request());
                saved.setDirty();
            }
        });
        return true;
    }

    static boolean awaitingSchedulePublication(Train train) {
        var transition = scheduleSwitches.get(train.id);
        return transition != null && transition.schedule() == train.runtime.schedule && transition.station().equals(train.currentStation);
    }

    static void publishScheduleSwitches() {
        State snapshot = state;
        scheduleSwitches.entrySet().removeIf(entry -> {
            var transition = entry.getValue();
            var train = Create.RAILWAYS.trains.get(entry.getKey());
            return train == null || train.runtime.schedule != transition.schedule()
                || !snapshot.config().patterns().containsKey(transition.pattern())
                || readySwitches.get(entry.getKey()) == transition.schedule();
        });
    }

    static Object tripStamp(UUID train) {
        return state.trips().get(train);
    }

    static boolean awaitingStationObservation(Train train) {
        var trip = state.trips().get(train.id);
        var sample = samples.get(train.id);
        return trip != null && (trip.schedule() != train.runtime.schedule || sample == null || sample.trip() != trip
            || !java.util.Objects.equals(train.currentStation, sample.station()));
    }

    static int stationCall(Train train) {
        var trip = state.trips().get(train.id);
        var sample = samples.get(train.id);
        return trip != null && trip.schedule() == train.runtime.schedule && sample != null && sample.trip() == trip
            && sample.call() >= 0 && java.util.Objects.equals(train.currentStation, sample.station()) ? trip.indices().get(sample.call()) : -1;
    }

    static boolean capture(MinecraftServer server, String key, UUID sourceTrain) {
        var pattern = state.config().patterns().get(key);
        var train = Create.RAILWAYS.trains.get(sourceTrain);
        if (pattern == null || train == null || train.runtime.schedule == null) {
            return false;
        }
        var indices = match(pattern, train.runtime.schedule, state.stations());
        if (indices == null) {
            return false;
        }
        var saved = RailServiceData.get(server);
        CompoundTag schedule = train.runtime.schedule.write(server.registryAccess());
        schedule.putInt("Progress", indices.getFirst() + 1);
        saved.templates.put(key, new RailServiceData.Template(pattern.calls().getFirst().station(), schedule));
        saved.setDirty();
        return true;
    }

    static List<String> choices(MinecraftServer server, UUID train) {
        if (DispatchPlans.route(train) != null) {
            return List.of();
        }
        var saved = RailServiceData.get(server);
        var trip = state.trips().get(train);
        if (trip == null) {
            return List.of();
        }
        return saved.templates.entrySet().stream().filter(entry -> state.config().patterns().containsKey(entry.getKey()))
            .filter(entry -> !entry.getKey().equals(trip.pattern().key()) && trip.pattern().calls().stream()
                .anyMatch(stop -> stop.station().equals(entry.getValue().station())))
            .map(Map.Entry::getKey).sorted().toList();
    }

    static String patternLabel(String key) {
        var pattern = state.config().patterns().get(key);
        return pattern == null ? key : pattern.name();
    }

    static boolean queue(MinecraftServer server, UUID train, String key, UUID player, boolean admin) {
        var target = Create.RAILWAYS.trains.get(train);
        var saved = RailServiceData.get(server);
        if (target == null || !admin && !player.equals(target.owner) || !choices(server, train).contains(key)) {
            return false;
        }
        saved.requests.put(train, new RailServiceData.Request(key, saved.templates.get(key).station(), player, admin));
        saved.setDirty();
        return true;
    }

    static int resolvedSections() { return state.paths().size(); }

    /** The line monitor's track diagram of a physical route, with a mark for each of the given trains that is on it. */
    static DispatchDiagram diagram(UUID routeId, List<UUID> trains) {
        return diagram(routeId, trains, null);
    }

    static DispatchDiagram diagram(UUID routeId, List<UUID> trains, net.createtraincontrol.lcd.train.StationDoors doors) {
        State s = state;
        var route = route(s, routeId);
        if (route == null) {
            return DispatchDiagram.EMPTY;
        }
        var where = new ArrayList<RailDiagram.Where>();
        for (UUID id : trains) {
            var sample = samples.get(id);
            var trip = s.trips().get(id);
            if (sample == null || sample.trip() != trip || lastTick - sample.ends().tick() > 40) {
                where.add(null);
                continue;
            }
            Boolean outbound = null;
            if (sample.station() != null && sample.activeLeg() >= 0) {
                outbound = leavesOutbound(s, trip, sample.activeLeg());
            }
            where.add(new RailDiagram.Where(sample.ends().head(), sample.station(), outbound));
        }
        try {
            return RailDiagram.build(s.config(), s.paths(), s.stations(), Map.of(), route.key(), where, RailDiagram.Topology.EMPTY, doors);
        } catch (RuntimeException error) {
            // The diagram only reads Create's track and signals; a failed read leaves the monitor's stop list in place.
            return DispatchDiagram.EMPTY;
        }
    }

    /** Whether the leg from a call runs towards later stations: the column of its next stop lies after its own. */
    private static Boolean leavesOutbound(State s, Trip trip, int call) {
        var calls = trip.pattern().calls();
        var from = s.stations().get(calls.get(call).station());
        var to = s.stations().get(calls.get((call + 1) % calls.size()).station());
        if (from == null || to == null) {
            return null;
        }
        // The diagram numbers columns from the first stop of the pattern's outward run.
        int a = -1, b = -1;
        for (int i = 0; i < calls.size(); i++) {
            var station = s.stations().get(calls.get(i).station());
            String name = station == null ? "" : station.name;
            if (a < 0 && name.equals(from.name)) {
                a = i;
            }
            if (b < 0 && name.equals(to.name)) {
                b = i;
            }
        }
        return a < 0 || b < 0 ? null : b > a;
    }
}
