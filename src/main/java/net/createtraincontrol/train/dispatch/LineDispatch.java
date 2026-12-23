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

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.mojang.logging.LogUtils;

import de.mrjulsen.crn.api.core.RailwayBackendApi;
import de.mrjulsen.crn.api.core.ref.StationRef;
import de.mrjulsen.crn.api.core.snapshot.StopSnapshot;
import de.mrjulsen.crn.api.core.snapshot.TrainSnapshot;
import de.mrjulsen.crn.core.train.LiveTrainState;
import net.createtraincontrol.train.TrainBrakeRelease;
import net.createtraincontrol.train.TrainMascon;
import net.createtraincontrol.train.TrainProtection;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class LineDispatch {
    static final int MAX_STOPS = 48, MAX_TRAINS = 64;
    static final int TICKS = 20;
    static final long UNKNOWN = Long.MIN_VALUE;
    private static final String SPACING_DELAY = "CfsDispatchSpacingDelay";

    record Route(UUID id, String name, int color) {}
    /** @param delay predicted minus scheduled arrival in ticks, or {@link #UNKNOWN} */
    record Call(int entry, String key, String legacyLive, String legacyScheduled, String station, String label,
                long departure, long arrival, int travelTicks, long delay) {}
    record Member(TrainSnapshot train, List<Call> calls, Call current, Call next, String pattern) {}
    record RouteView(Route route, List<Member> trains, long now) {}
    private record StopPattern(int first, String fingerprint) {
        private String key(int index, int stops) {
            return fingerprint + "/" + Math.floorMod(index - first, stops);
        }
    }
    private record Spacing(String arrival, String departure) { }
    /**
     * What one train must do. {@code interval} is the target arrival interval in ticks, {@code dwell} the target stop
     * time in seconds for each call, already resolved from the line default and the station overrides.
     */
    private record Directive(UUID computer, UUID owner, UUID route, String dimension, boolean admin, boolean powered, boolean stopped,
                             int interval, int defaultDwell,
                             Map<String, Integer> dwell, Map<Integer, Call> calls, Map<Integer, Spacing> headways, long now, long gameTick,
                             Map<String, List<Prediction>> departures, Object tripStamp) {
        private StopKey key(String stop) {
            return new StopKey(computer, route, stop);
        }

        private String headway(Call call, boolean arriving) {
            var key = headways.get(call.entry());
            return key == null ? call.key() : arriving ? key.arrival() : key.departure();
        }
    }
    private record Prediction(UUID train, long time) {}
    private record StopKey(UUID computer, UUID route, String stop) {
        private boolean registeredIn(DispatchData saved) {
            var line = saved.lines.get(computer);
            return line != null && route.equals(line.route);
        }
    }
    private record Departure(UUID train, long tick, long gap) {}
    record DepartureHold(int interval, int dwell, long departure) {
        boolean matches(int interval, int dwell) {
            return this.interval == interval && this.dwell == dwell;
        }
    }
    private enum HoldState { NONE, TIMED, PRIORITY, PRIORITY_RELEASED, STOPPED }
    private static final class Visit {
        final UUID computer, route;
        final com.simibubi.create.content.trains.schedule.Schedule schedule;
        final Object tripStamp;
        UUID station;
        UUID approaching;
        boolean arrivedInService;
        Call call;
        long arrival;
        double spacingDelay;
        long spacingHoldStart = UNKNOWN;
        long spacingHoldEnd = UNKNOWN;
        long priorityDeadline = UNKNOWN;
        volatile long priorityRelease = UNKNOWN;
        Integer effectiveDwell;
        DepartureHold hold;
        volatile HoldState holding = HoldState.NONE;
        double pace = 1;
        /** The game tick of the train's own latest tick. */
        volatile long tick;
        /** The stop this train last left, the tick it left and its departure gap behind the train before it there. */
        String left;
        long leftTick = UNKNOWN, leftGap = UNKNOWN;
        /** Distance to the next stop when the train left, and the lowest pace it ran at on this leg. */
        double legDistance = -1, legPace = 1;
        boolean legBlocked;

        Visit(Directive control, Train train) {
            computer = control.computer();
            route = control.route();
            schedule = train.runtime.schedule;
            tripStamp = control.tripStamp();
            spacingDelay = migrateSpacing(train);
        }

        boolean matches(Directive control, Train train) {
            return computer.equals(control.computer()) && route.equals(control.route()) && schedule == train.runtime.schedule && tripStamp == control.tripStamp();
        }

        void saveSpacing(UUID train) {
            var saved = savedData;
            if (saved == null) {
                return;
            }
            if (spacingDelay <= 0) {
                saved.spacing.remove(train);
            } else {
                saved.spacing.put(train, spacingDelay);
            }
            saved.setDirty();
        }
    }

    private static volatile DispatchData savedData;
    static List<Route> routes = List.of();
    static Map<UUID, RouteView> views = Map.of();
    private static volatile Map<UUID, Directive> directives = Map.of();
    private static volatile Set<UUID> watched = Set.of();
    private record Closure(DispatchTracks.Key line, UUID owner) { }
    private record Closures(Set<UUID> network, Map<UUID, Set<Closure>> byBlock) { }
    private static volatile Closures closures = new Closures(Set.of(), Map.of());
    private record ProtectionSample(long tick, DispatchPanel.Protection value) {}
    private static final Map<UUID, ProtectionSample> protections = new ConcurrentHashMap<>();
    private static final Map<UUID, Visit> visits = new ConcurrentHashMap<>();

    /** The state of the departure hold the line controller keeps on a train (for the proving harnesses' logs). */
    static String holdingState(Train train) {
        var visit = visits.get(train.id);
        return visit == null ? "no-visit" : visit.holding + (visit.hold == null ? "" : "+hold");
    }
    /** Trains the operation panel told to leave now, and the station they stood at; forgotten once they stand elsewhere. */
    private static final Map<UUID, UUID> forcedAt = new ConcurrentHashMap<>();
    private static final Map<StopKey, Departure> departures = new ConcurrentHashMap<>();
    private static final Map<StopKey, Departure> arrivals = new ConcurrentHashMap<>();
    /** Measured running time to each stop at the normal pace, in ticks, smoothed over the trips. */
    private static final Map<StopKey, Double> legs = new ConcurrentHashMap<>();
    /** Slowest share of the normal running speed the control asks for between stations. */
    static final double MIN_PACE = .6;
    private static boolean reported;

    private LineDispatch() {}

    public static boolean blockClosed(UUID id) {
        return id != null && closures.network().contains(id);
    }

    public static boolean blockClosed(UUID id, Train train) {
        if (id == null) {
            return false;
        }
        var rules = closures;
        if (rules.network().contains(id)) {
            return true;
        }
        var restrictions = rules.byBlock().get(id);
        if (train == null || restrictions == null) {
            return false;
        }
        var directive = directives.get(train.id);
        return restrictions.stream().anyMatch(restriction -> restriction.owner().equals(train.owner)
            && (DispatchPlans.belongs(train.id, restriction.line().route())
                || directive != null && directive.route().equals(restriction.line().route())));
    }

    public static boolean hasClosedBlocks() {
        var rules = closures;
        return !rules.network().isEmpty() || !rules.byBlock().isEmpty();
    }

    static void publishClosures(DispatchData saved) {
        var network = new java.util.HashSet<UUID>();
        var scoped = new HashMap<UUID, Set<Closure>>();
        for (var line : saved.lines.values()) {
            if (!line.powered || !line.enabled || line.route == null || line.closedBlocks.isEmpty()) {
                continue;
            }
            var closure = new Closure(DispatchTracks.Key.of(line), line.owner);
            for (UUID block : line.closedBlocks) {
                var group = Create.RAILWAYS.signalEdgeGroups.get(block);
                if (group == null || group.fallbackGroup) {
                    continue;
                }
                if (line.admin) {
                    network.add(block);
                } else {
                    scoped.computeIfAbsent(block, ignored -> new java.util.HashSet<>()).add(closure);
                }
            }
        }
        scoped.replaceAll((block, owners) -> Set.copyOf(owners));
        closures = new Closures(Set.copyOf(network), Map.copyOf(scoped));
    }

    public static void started(ServerStartedEvent event) {
        var server = event.getServer();
        savedData = DispatchData.get(server);
        publishClosures(savedData);
        DispatchPlans.get(server).publish(savedData);
        directives = Map.copyOf(savedStops(DispatchData.get(server), server.overworld().getGameTime()));
    }

    public static void stopped(ServerStoppedEvent event) {
        DispatchPlans.clear();
        RailServices.clear();
        closures = new Closures(Set.of(), Map.of());
        savedData = null;
        directives = Map.of();
        visits.clear();
        departures.clear();
        arrivals.clear();
        legs.clear();
        watched = Set.of();
        protections.clear();
        views = Map.of();
        routes = List.of();
        reported = false;
    }

    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        long tick = server.overworld().getGameTime();
        if (tick % 5 != 0) {
            return;
        }
        var saved = DispatchData.get(server);
        if (tick % 40 == 0 && !Create.RAILWAYS.trackNetworks.isEmpty()) {
            for (var line : saved.lines.values()) {
                if (line.closedBlocks.removeIf(id -> !Create.RAILWAYS.signalEdgeGroups.containsKey(id))) {
                    saved.setDirty();
                }
            }
        }
        publishClosures(saved);
        var plans = DispatchPlans.get(server);
        try {
            DispatchTracks.refresh(saved, plans, tick);
            plans.publish(saved);
            RailServices.tickTime(tick);
            RailServices.update(server, tick);
        } catch (LinkageError | RuntimeException error) {
            if (!reported) {
                LogUtils.getLogger().warn("CTCS could not update registered railway services", error);
                reported = true;
            }
        }
        if (saved.lines.isEmpty()) {
            directives = Map.of();
            visits.clear();
            departures.clear();
            arrivals.clear();
            legs.clear();
            watched = Set.of();
            protections.clear();
            views = Map.of();
            RailServices.publishScheduleSwitches();
            return;
        }
        try {
            readNavigator(saved, tick);
            if (RailwayBackendApi.isActive()) {
                RailServices.publishScheduleSwitches();
            }
        } catch (LinkageError | RuntimeException error) {
            var previous = new HashMap<>(directives);
            previous.entrySet().removeIf(entry -> {
                var directive = entry.getValue();
                var line = saved.lines.get(directive.computer());
                return line == null || !line.enabled || !directive.route().equals(line.route) || !line.powered || directive.stopped();
            });
            previous.putAll(savedStops(saved, tick));
            directives = Map.copyOf(previous);
            if (!reported) {
                LogUtils.getLogger().warn("CTCS dispatch could not read the Railways Navigator backend", error);
                reported = true;
            }
        }
        visits.keySet().removeIf(id -> !directives.containsKey(id) && !RailServices.managed(id));
        protections.keySet().removeIf(id -> !watched.contains(id));
        if (tick % 200 == 0) {
            if (saved.spacing.keySet().removeIf(id -> !Create.RAILWAYS.trains.containsKey(id))) {
                saved.setDirty();
            }
            departures.entrySet().removeIf(entry -> tick - entry.getValue().tick() > 36_000 || !entry.getKey().registeredIn(saved));
            arrivals.entrySet().removeIf(entry -> tick - entry.getValue().tick() > 36_000 || !entry.getKey().registeredIn(saved));
            legs.keySet().removeIf(key -> !key.registeredIn(saved));
        }
    }

    static void readNavigator(DispatchData saved, long tick) {
        if (!RailwayBackendApi.isActive()) {
            directives = Map.copyOf(savedStops(saved, tick));
            views = Map.of();
            routes = List.of();
            watched = Set.of();
            return;
        }
        long now = RailwayBackendApi.getCurrentTime();
        if (routes.isEmpty() || tick % 40 == 0) {
            var legacy = RailwayBackendApi.getAllLines().stream().filter(line -> line.line().isKnown())
                .map(line -> new Route(line.id(), line.name(), line.line().color() == null ? 0x62c5af : line.line().color().getAsARGB() & 0xffffff));
            routes = java.util.stream.Stream.concat(RailServices.routes().stream(), legacy)
                .sorted(Comparator.comparing(Route::name).thenComparing(Route::id)).toList();
        }
        Map<UUID, RouteView> shown = new HashMap<>();
        Map<UUID, Directive> controls = savedStops(saved, tick);
        // A confirmed move to a different line supersedes an old hold. During
        // backend start-up, keep the explicit per-train hold already saved.
        controls.entrySet().removeIf(entry -> {
            var train = RailwayBackendApi.getTrain(entry.getKey()).orElse(null);
            var control = entry.getValue();
            if (RailServices.physical(control.route()) || train == null || !train.hasLine() || control.route().equals(train.line().id())
                    || control.route().equals(DispatchPlans.route(entry.getKey()))) {
                return false;
            }
            var line = saved.lines.get(control.computer());
            line.held.remove(entry.getKey());
            line.suspended.remove(entry.getKey());
            saved.setDirty();
            return true;
        });
        Set<UUID> selected = new HashSet<>();
        Set<UUID> report = new HashSet<>();
        saved.lines.values().forEach(line -> selected.add(line.route));
        for (Route route : routes) {
            if (!selected.contains(route.id())) {
                continue;
            }
            List<Member> trains;
            if (RailServices.physical(route.id())) {
                trains = RailServices.members(route.id());
            } else {
                var definition = RailwayBackendApi.getLine(route.id()).orElse(null);
                if (definition == null) {
                    continue;
                }
                trains = definition.trainIds().stream().sorted().limit(MAX_TRAINS).map(RailwayBackendApi::getTrain)
                    .flatMap(java.util.Optional::stream).filter(train -> train.hasLine() && route.id().equals(train.line().id()))
                    .map(train -> member(route.id(), train)).toList();
            }
            var joined = new java.util.LinkedHashMap<UUID, Member>();
            for (var member : trains) {
                UUID id = member.train().trainId();
                UUID assignment = DispatchPlans.route(id);
                if (assignment == null || route.id().equals(assignment) || RailServices.managed(id)) {
                    joined.put(id, member);
                }
            }
            com.simibubi.create.Create.RAILWAYS.trains.values().stream().filter(train -> route.id().equals(DispatchPlans.route(train.id)))
                .sorted(Comparator.comparing(train -> train.id)).limit(MAX_TRAINS).forEach(train -> {
                    if (!RailServices.managed(train.id) || !joined.containsKey(train.id)) {
                        RailwayBackendApi.getTrain(train.id).ifPresent(snapshot -> joined.put(train.id, assignedMember(route.id(), train, snapshot)));
                    }
                });
            trains = joined.values().stream().limit(MAX_TRAINS).toList();
            shown.put(route.id(), new RouteView(route, trains, now));
            for (var line : saved.lines.values()) {
                if (!route.id().equals(line.route)) {
                    continue;
                }
                if (line.powered) {
                    for (var member : trains) {
                        if (inDimension(line.dimension, member.train())) {
                            report.add(member.train().trainId());
                        }
                    }
                }
                if (line.enabled) {
                    assign(saved, line, trains, tick, now, controls);
                }
            }
        }
        views = Map.copyOf(shown);
        directives = Map.copyOf(controls);
        controls.forEach((id, control) -> {
            var train = com.simibubi.create.Create.RAILWAYS.trains.get(id);
            if (train != null && control.calls().containsKey(DispatchPlans.departureStop(train))) {
                DispatchPlans.published(id, train.runtime.schedule);
            }
        });
        watched = Set.copyOf(report);
    }

    private static Map<UUID, Directive> savedStops(DispatchData saved, long tick) {
        Map<UUID, Directive> controls = new HashMap<>();
        for (var line : saved.lines.values()) {
            if (!line.enabled || line.route == null) {
                continue;
            }
            var hold = new Directive(line.computer, line.owner, line.route, line.dimension, line.admin, false, true,
                line.interval * TICKS, line.defaultDwell, Map.of(), Map.of(), Map.of(), tick, tick, Map.of(), null);
            line.held.forEach(id -> retainHold(controls, id, line, hold));
            if (line.stopped) {
                line.suspended.forEach(id -> retainHold(controls, id, line, hold));
            }
        }
        return controls;
    }

    private static void retainHold(Map<UUID, Directive> controls, UUID id, DispatchData.Line line, Directive hold) {
        var plan = DispatchPlans.assignedPlan(id);
        if (plan == null || plan.outgoing().isEmpty() || DispatchPlans.belongs(id, line)) {
            controls.put(id, hold);
        }
    }

    private static Member member(UUID route, TrainSnapshot train) {
        var journey = RailwayBackendApi.getJourney(train.trainId()).orElse(null);
        if (journey == null || !journey.cyclic() || journey.stops().size() > MAX_STOPS) {
            return new Member(train, List.of(), null, null, "");
        }
        // A route assignment can change at a schedule section; treat only a complete
        // single-line circulation as one set of stations for automatic spacing.
        boolean oneLine = journey.sections().stream().allMatch(section -> route.equals(section.line().id()));
        var stops = journey.stops();
        if (!oneLine || stops.size() < 2 || stops.stream().anyMatch(stop -> stop.stationFilter().isBlank())) {
            return new Member(train, List.of(), null, null, "");
        }
        // Navigator can change the resolved platform or its provisional name between snapshots.
        // Stop settings follow the schedule's stable station selectors.
        var ids = stops.stream().map(stop -> stationKey(StationRef.of(stop.stationFilter()))).toList();
        var pattern = pattern(ids);
        var liveIds = stops.stream().map(stop -> stationKey(stop.station())).toList();
        var scheduledIds = stops.stream().map(stop -> stationKey(stop.scheduledStation())).toList();
        var legacyLive = ids.equals(liveIds) ? pattern : pattern(liveIds);
        var legacyScheduled = liveIds.equals(scheduledIds) ? legacyLive : ids.equals(scheduledIds) ? pattern : pattern(scheduledIds);
        var calls = new ArrayList<Call>();
        for (int j = 0; j < ids.size(); j++) {
            int index = (pattern.first() + j) % ids.size();
            StopSnapshot stop = stops.get(index);
            var station = stop.station().isKnown() ? stop.station() : stop.scheduledStation();
            boolean known = stop.realtime().isKnown();
            calls.add(new Call(stop.entryIndex(), pattern.key(index, ids.size()), legacyLive.key(index, ids.size()),
                legacyScheduled.key(index, ids.size()), station.name(), station.displayName(),
                known ? stop.realtime().departure() : UNKNOWN, known ? stop.realtime().arrival() : UNKNOWN, stop.legDurationTicks(),
                known && stop.scheduled().isKnown() ? stop.realtime().arrival() - stop.scheduled().arrival() : UNKNOWN));
        }
        var current = call(calls, journey.currentStop().orElse(null));
        var next = call(calls, journey.nextStop().orElse(null));
        // CRN's current visit follows Create's current schedule entry, which is
        // already the destination while Navigation is active.
        if (train.position().distanceToNextStop() >= 0 && current != null) {
            next = current;
            var previous = calls.get(Math.floorMod(calls.indexOf(current) - 1, calls.size()));
            current = previous.station().equals(train.currentStation().name()) ? previous : null;
        }
        return new Member(train, List.copyOf(calls), current, next, pattern.fingerprint());
    }

    private static String stationKey(StationRef station) {
        return station.hasTag() ? station.tagId().toString() : station.name();
    }

    private static Member assignedMember(UUID route, Train train, TrainSnapshot snapshot) {
        var schedule = train.runtime.schedule;
        if (!DispatchPlans.follows(schedule) || schedule.entries.size() < 3 || train.graph == null) {
            return member(route, snapshot);
        }
        var journey = RailwayBackendApi.getJourney(train.id).orElse(null);
        var plan = DispatchPlans.assignedPlan(train.id);
        int stopCount = schedule.entries.size() - 1;
        var calls = new ArrayList<Call>();
        for (int index = 1; index < schedule.entries.size(); index++) {
            UUID id = DispatchPlans.stopAt(train, index);
            UUID active = DispatchPlans.actualStopAt(train, index);
            var station = active == null ? null : train.graph.getPoint(EdgePointType.STATION, active);
            if (station == null && id != null) {
                station = train.graph.getPoint(EdgePointType.STATION, id);
            }
            if (station == null) {
                return new Member(snapshot, List.of(), null, null, "");
            }
            if (plan != null && plan.stops().size() == stopCount && !plan.controller(index - 1).route().equals(route)
                    && !plan.controller(Math.floorMod(index - 2, stopCount)).route().equals(route)) {
                continue;
            }
            int entry = index;
            var timing = journey == null ? null : journey.stops().stream().filter(stop -> stop.entryIndex() == entry).findFirst().orElse(null);
            boolean known = timing != null && timing.realtime().isKnown();
            String key = id + "/" + index;
            String sharedKey = plan != null && plan.stops().size() == stopCount && id.equals(plan.stops().get(index - 1))
                ? plan.callKey(index - 1) : key;
            calls.add(new Call(index, sharedKey, key, key, station.name, DispatchTracks.stationName(id),
                known ? timing.realtime().departure() : UNKNOWN, known ? timing.realtime().arrival() : UNKNOWN,
                timing == null ? 0 : timing.legDurationTicks(), known && timing.scheduled().isKnown()
                    ? timing.realtime().arrival() - timing.scheduled().arrival() : UNKNOWN));
        }
        int current = train.runtime.state == ScheduleRuntime.State.POST_TRANSIT ? train.runtime.currentEntry : DispatchPlans.departureStop(train);
        int next = train.runtime.state == ScheduleRuntime.State.POST_TRANSIT ? current % stopCount + 1 : Math.max(1, train.runtime.currentEntry);
        return new Member(snapshot, List.copyOf(calls), calls.stream().filter(call -> call.entry() == current).findFirst().orElse(null),
            calls.stream().filter(call -> call.entry() == next).findFirst().orElse(null), DispatchPlans.pattern(train.id));
    }

    private static StopPattern pattern(List<String> ids) {
        int start = 0;
        String pattern = null;
        for (int i = 0; i < ids.size(); i++) {
            StringBuilder candidate = new StringBuilder();
            for (int j = 0; j < ids.size(); j++) {
                String id = ids.get((i + j) % ids.size());
                candidate.append(id.length()).append(':').append(id);
            }
            String value = candidate.toString();
            if (pattern == null || value.compareTo(pattern) < 0) {
                start = i;
                pattern = value;
            }
        }
        return new StopPattern(start, UUID.nameUUIDFromBytes(pattern.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());
    }

    private static Call call(List<Call> calls, StopSnapshot stop) {
        return stop == null ? null : calls.stream().filter(c -> c.entry() == stop.entryIndex()).findFirst().orElse(null);
    }

    private static void assign(DispatchData saved, DispatchData.Line line, List<Member> trains, long tick, long now, Map<UUID, Directive> controls) {
        boolean physical = RailServices.physical(line.route);
        var eligible = trains.stream().filter(member -> !member.calls().isEmpty() && belongs(line, member.train()))
            .filter(member -> {
                UUID id = member.train().trainId();
                if (DispatchPlans.route(id) != null && !RailServices.managed(id)) {
                    return DispatchPlans.belongs(id, line);
                }
                return physical ? RailServices.mayControl(id, line.route) : !RailServices.managed(id);
            }).toList();
        Map<String, List<Prediction>> predictions = new HashMap<>();
        var headways = new HashMap<UUID, Map<Integer, Spacing>>();
        for (Member member : eligible) {
            UUID id = member.train().trainId();
            var group = headways(member);
            headways.put(id, group);
            if (line.holds(member.train().trainId()) || !member.train().liveState().isOperating()) {
                continue;
            }
            for (Call call : member.calls()) {
                if (call.departure() >= now && call.departure() - now < 18_000) {
                    predictions.computeIfAbsent(group.get(call.entry()).departure(), key -> new ArrayList<>())
                        .add(new Prediction(member.train().trainId(), call.departure()));
                }
            }
        }
        predictions.replaceAll((key, values) -> values.stream().sorted(Comparator.comparingLong(Prediction::time)).toList());
        Map<String, List<Prediction>> future = Map.copyOf(predictions);
        for (Member member : eligible) {
            UUID id = member.train().trainId();
            var priorControl = controls.get(id);
            if (priorControl != null && priorControl.stopped() && !priorControl.computer().equals(line.computer)) {
                continue;
            }
            Map<Integer, Call> calls = new HashMap<>();
            Map<String, Integer> dwell = new HashMap<>();
            member.calls().forEach(call -> {
                calls.put(call.entry(), call);
                if (line.migrateDwell(call)) {
                    saved.setDirty();
                }
                int override = line.dwellOverride(call);
                dwell.put(call.key(), physical && override < 0 ? RailServices.dwell(id, line.defaultDwell) : line.dwellFor(call));
            });
            if (line.stopped && !line.released.contains(id) && line.suspended.add(id)) {
                saved.setDirty();
            }
            controls.put(id, new Directive(line.computer, line.owner, line.route, line.dimension, line.admin, line.powered,
                line.holds(id), (physical ? RailServices.interval(id, line.interval) : line.interval) * TICKS,
                physical ? RailServices.dwell(id, line.defaultDwell) : line.defaultDwell,
                Map.copyOf(dwell), Map.copyOf(calls), headways.get(id), now, tick, future, physical ? RailServices.tripStamp(id) : null));
        }
    }

    private static Map<Integer, Spacing> headways(Member member) {
        var calls = member.calls();
        UUID train = member.train().trainId();
        var sign = RailServices.sign(train);
        UUID service = sign != null && sign.id() != null ? sign.id() : member.train().category().id();
        var plan = DispatchPlans.assignedPlan(train);
        var result = new HashMap<Integer, Spacing>();
        for (int i = 0; i < calls.size(); i++) {
            var call = calls.get(i);
            String from = stationKey(StationRef.of(call.station()));
            String to = stationKey(StationRef.of(calls.get((i + 1) % calls.size()).station()));
            String previous = stationKey(StationRef.of(calls.get(Math.floorMod(i - 1, calls.size())).station()));
            if (plan != null && call.entry() >= 1 && call.entry() <= plan.stops().size()) {
                from = DispatchTracks.stationGroup(plan.stops().get(call.entry() - 1));
                to = DispatchTracks.stationGroup(plan.stops().get(call.entry() % plan.stops().size()));
                previous = DispatchTracks.stationGroup(plan.stops().get(Math.floorMod(call.entry() - 2, plan.stops().size())));
            }
            String prefix = "spacing/" + service + "/";
            result.put(call.entry(), new Spacing(prefix + previous + "/" + from, prefix + from + "/" + to));
        }
        return Map.copyOf(result);
    }

    /** How many ticks behind its timetable the train is at the stop it stands at: 0 when on time, unknown or not dispatched. */
    public static long lateTicks(Train train) {
        var control = eligible(train);
        var visit = visits.get(train.id);
        if (control == null || visit == null || !visit.matches(control, train) || visit.call == null) {
            return 0;
        }
        long delay = control.calls().getOrDefault(visit.call.entry(), visit.call).delay();
        return delay == UNKNOWN ? 0 : Math.max(0, delay);
    }

    /** Seconds a train keeps standing when a higher train waits behind it for the block it stands in. */
    static final int BLOCKING_DWELL = 10;

    static int recoveredDwell(int normal, long delay, double spacingDelay) {
        if (normal <= 10 || delay == UNKNOWN || delay <= spacingDelay) {
            return normal;
        }
        int recoverable = (int) Math.min(normal - 10, (delay - spacingDelay) / TICKS);
        return normal - recoverable;
    }

    static double forecastPace(Train train) {
        var visit = visits.get(train.id);
        return visit == null || visit.schedule != train.runtime.schedule ? 1 : visit.pace;
    }

    static int forecastDwell(Train train, int entry, int fallback) {
        var control = directives.get(train.id);
        var call = control == null ? null : control.calls().get(entry);
        if (call == null || !control.powered()) {
            return fallback * TICKS;
        }
        var visit = visits.get(train.id);
        int dwell = control.dwell().getOrDefault(call.key(), control.defaultDwell());
        if (visit != null && visit.matches(control, train) && visit.call != null && visit.call.entry() == entry
                && visit.effectiveDwell != null) {
            dwell = Math.min(dwell, visit.effectiveDwell);
        }
        return dwell * TICKS;
    }

    /** The standing train's dwell and spacing hold, excluding the priority hold being calculated. */
    static long forecastDeparture(Train train, int entry, long now, int fallbackDwell) {
        var control = directives.get(train.id);
        var visit = visits.get(train.id);
        if (visit == null || control == null || !visit.matches(control, train) || !java.util.Objects.equals(train.currentStation, visit.station)
                || visit.call == null || visit.call.entry() != entry) {
            return now + forecastDwell(train, entry, fallbackDwell);
        }
        long ready = visit.arrival + forecastDwell(train, entry, fallbackDwell);
        if (visit.hold != null) {
            ready = Math.max(ready, visit.hold.departure());
        }
        long overdue = Math.clamp(now - ready, 0, 60 * TICKS);
        return Math.max(ready, now + overdue);
    }

    /**
     * "Depart now" on the operation panel: the train standing at a station leaves as soon as it can. Its schedule's wait conditions
     * count as met, and the dwell, the spacing and priority holds, the section departure gate and the departure melody are skipped.
     * A hold on the train or the line, a busy single line, signals and the door closing still apply. False when it does not stand.
     */
    public static boolean forceDeparture(Train train) {
        var at = train.getCurrentStation();
        var runtime = train.runtime;
        if (at == null || Math.abs(train.speed) > 1e-4 || runtime.getSchedule() == null || runtime.paused) {
            return false;
        }
        forcedAt.put(train.id, at.id);
        if (runtime.state == ScheduleRuntime.State.POST_TRANSIT && runtime.currentEntry >= 0
                && runtime.currentEntry < runtime.getSchedule().entries.size()) {
            var columns = runtime.getSchedule().entries.get(runtime.currentEntry).conditions;
            if (!columns.isEmpty() && !runtime.conditionProgress.isEmpty()) {
                runtime.conditionProgress.set(0, columns.getFirst().size());
            }
        }
        TrainBrakeRelease.hurry(train);
        return true;
    }

    /** Whether the operation panel forced this train's departure from the station it stands at. */
    public static boolean forced(Train train) {
        var station = forcedAt.get(train.id);
        if (station == null) {
            return false;
        }
        var at = train.getCurrentStation();
        if (at == null || !at.id.equals(station)) {
            forcedAt.remove(train.id, station);
            return false;
        }
        return true;
    }

    /**
     * Seconds until a standing train leaves by what is known now: the timed waits of its schedule, the dispatcher's dwell and
     * holds, and the departure melody, doors and brake release. -1 when it does not stand at a station or waits for something
     * without a time (a cargo or redstone condition, a busy single line, a hold).
     */
    public static int departureSeconds(Train train, long now) {
        var runtime = train.runtime;
        if (train.getCurrentStation() == null || Math.abs(train.speed) > 1e-4 || runtime.getSchedule() == null || runtime.paused) {
            return -1;
        }
        int sequence = TrainBrakeRelease.sequenceLeft(train);
        if (sequence >= 0) {
            return (sequence + TICKS - 1) / TICKS;
        }
        long wait = 0;
        if (runtime.state == ScheduleRuntime.State.POST_TRANSIT && runtime.currentEntry >= 0
                && runtime.currentEntry < runtime.getSchedule().entries.size()) {
            wait = conditionTicks(runtime.getSchedule().entries.get(runtime.currentEntry).conditions,
                runtime.conditionProgress, runtime.conditionContext);
            if (wait < 0) {
                return -1;
            }
        }
        var control = directives.get(train.id);
        var visit = visits.get(train.id);
        if (control != null && control.powered() && visit != null && visit.matches(control, train) && visit.call != null && !forced(train)) {
            if (control.stopped() || visit.holding == HoldState.STOPPED) {
                return -1;
            }
            int dwell = control.dwell().getOrDefault(visit.call.key(), control.defaultDwell());
            if (visit.effectiveDwell != null) {
                dwell = Math.min(dwell, visit.effectiveDwell);
            }
            long ready = visit.arrival + dwell * (long) TICKS;
            if (visit.hold != null) {
                ready = Math.max(ready, visit.hold.departure());
            }
            if (visit.priorityRelease != UNKNOWN) {
                ready = Math.max(ready, visit.priorityRelease);
            }
            if (ready <= now && visit.holding != HoldState.NONE && visit.holding != HoldState.PRIORITY_RELEASED) {
                return -1; // Held past every known time: a busy single line or the section's departure gate.
            }
            // The dispatcher's times include the doors closing and the brake release, which the sequence below counts.
            wait = Math.max(wait, ready - now - TrainBrakeRelease.dispatchDelay(train, dwell * TICKS));
        }
        return (int) ((wait + TrainBrakeRelease.sequenceTicks(train) + TICKS - 1) / TICKS);
    }

    /**
     * Ticks until Create's wait conditions of a stop are met: the first group (column) to finish, each group's conditions one after
     * another. Only timed waits have a time; -1 when every group still has another kind of condition.
     */
    static long conditionTicks(List<List<com.simibubi.create.content.trains.schedule.condition.ScheduleWaitCondition>> columns,
                               List<Integer> progress, List<net.minecraft.nbt.CompoundTag> context) {
        if (columns.isEmpty()) {
            return 0;
        }
        long best = -1;
        for (int i = 0; i < columns.size(); i++) {
            var column = columns.get(i);
            int done = i < progress.size() ? progress.get(i) : 0;
            long ticks = 0;
            for (int j = done; j < column.size() && ticks >= 0; j++) {
                if (!(column.get(j) instanceof com.simibubi.create.content.trains.schedule.condition.ScheduledDelay delay)) {
                    ticks = -1;
                } else {
                    int elapsed = j == done && i < context.size() ? context.get(i).getInt("Time") : 0;
                    ticks += Math.max(0, delay.totalWaitTicks() - elapsed);
                }
            }
            if (ticks >= 0 && (best < 0 || ticks < best)) {
                best = ticks;
            }
        }
        return best;
    }

    /** Move old schedule metadata into the train's own saved dispatch state once. */
    static double migrateSpacing(Train train) {
        var saved = savedData;
        if (saved == null) {
            return 0;
        }
        var schedule = train.runtime.schedule;
        if (schedule != null && !schedule.entries.isEmpty()) {
            var instruction = schedule.entries.getFirst().instruction.getData();
            var old = instruction.getCompound(SPACING_DELAY);
            if (instruction.contains(SPACING_DELAY)) {
                instruction.remove(SPACING_DELAY);
                double ticks = old.getDouble("Ticks");
                if (old.hasUUID("Train") && old.getUUID("Train").equals(train.id) && Double.isFinite(ticks) && ticks > 0
                        && saved.spacing.putIfAbsent(train.id, ticks) == null) {
                    saved.setDirty();
                }
            }
        }
        return saved.spacing.getOrDefault(train.id, 0d);
    }

    /** Navigator supplies arrivals. The managed departure also includes this mod's dwell and the current departure hold. */
    public static long boardDeparture(Train train, int entry, long arrival, long published, boolean realtime, long boardNow) {
        if (arrival < 0 || train == null) {
            return published;
        }
        var control = directives.get(train.id);
        var call = control == null ? null : control.calls().get(entry);
        if (call == null || !control.powered()) {
            return published;
        }
        int dwell = control.dwell().getOrDefault(call.key(), control.defaultDwell());
        var visit = visits.get(train.id);
        if (realtime && visit != null && visit.matches(control, train) && visit.call != null && visit.call.entry() == entry
                && train.currentStation != null && train.currentStation.equals(visit.station) && train.navigation.destination == null) {
            int actual = visit.effectiveDwell == null ? recoveredDwell(dwell, call.delay(), visit.spacingDelay)
                : Math.min(dwell, visit.effectiveDwell);
            long elapsed = Math.max(0, control.gameTick() - visit.arrival);
            long remaining = Math.max(0, actual * (long) TICKS - elapsed);
            if (!DispatchPlans.follows(train.runtime.schedule) && train.runtime.state == ScheduleRuntime.State.POST_TRANSIT
                    && published >= arrival) {
                remaining = Math.max(remaining, published - arrival - elapsed);
            }
            if (visit.hold != null) {
                remaining = Math.max(remaining, visit.hold.departure() - control.gameTick());
            }
            if (visit.priorityRelease != UNKNOWN) {
                remaining = Math.max(remaining, visit.priorityRelease - control.gameTick());
            }
            // Navigator may already have rolled the raw departure to the next cycle while this mod still holds this stop.
            return boardNow + remaining;
        }
        if (realtime && visit != null && visit.matches(control, train)) {
            dwell = recoveredDwell(dwell, call.delay(), visit.spacingDelay);
        }
        return estimatedDeparture(published, arrival, dwell);
    }

    static long estimatedDeparture(long published, long arrival, int dwell) {
        return arrival < 0 || dwell == 0 ? published : Math.max(published, arrival + dwell * (long) TICKS);
    }

    static boolean belongs(DispatchData.Line line, TrainSnapshot train) {
        return (line.admin || line.owner.equals(train.ownerId())) && inDimension(line.dimension, train);
    }

    private static boolean inDimension(String dimension, TrainSnapshot train) {
        return train.position().dimensions().size() <= 1 && train.position().dimension() != null
            && dimension.equals(train.position().dimension().toString());
    }

    static String status(DispatchData.Line line, Member member, DispatchPanel.Protection protection) {
        var train = member.train();
        if (!belongs(line, train) || member.calls().isEmpty() || !train.liveState().isOperating()) {
            return "outside";
        }
        var visit = visits.get(train.trainId());
        if (train.position().position() == null) {
            return "unknown";
        }
        LiveTrainState state = train.liveState();
        if (line.enabled && line.holds(train.trainId())) {
            if (visit != null && visit.holding == HoldState.STOPPED) {
                return "held";
            }
            if (state == LiveTrainState.WAITING_FOR_SIGNAL || protection.signalWait()) {
                return "signal";
            }
            return state == LiveTrainState.STALLED ? "stalled" : "stopping";
        }
        if (protection.signalWait()) {
            return "signal";
        }
        return switch (state) {
            case AT_STATION -> visit == null ? "station" : switch (visit.holding) {
                case TIMED -> "waiting";
                case PRIORITY -> "priority_wait";
                case PRIORITY_RELEASED -> "priority_release";
                default -> "station";
            };
            case EN_ROUTE -> "running";
            case WAITING_FOR_SIGNAL -> "signal";
            case STALLED -> "stalled";
            default -> "outside";
        };
    }

    private static long predictionGap(List<Prediction> predictions, UUID id, long time, boolean ahead) {
        long result = Long.MAX_VALUE;
        for (Prediction prediction : predictions) {
            if (!prediction.train().equals(id)) {
                long gap = ahead ? time - prediction.time() : prediction.time() - time;
                if (gap >= 0) {
                    result = Math.min(result, gap);
                }
            }
        }
        return result;
    }

    /**
     * Extra hold at a stop, in ticks, before a train that could leave {@code front} ticks after the train ahead of it.
     * Below the target it waits for the target spacing, at most one interval. At or beyond the target it splits the
     * difference with the train behind ({@code rear} ticks later, {@link Long#MAX_VALUE} when unknown), at most 30 s, so
     * a line with too few trains for the target still spreads them evenly.
     */
    static long adjustment(long goal, long front, long rear) {
        if (front < 0) {
            return 0;
        }
        if (front < goal) {
            return Math.min(goal - front, goal);
        }
        if (rear == Long.MAX_VALUE || rear <= front) {
            return 0;
        }
        return Math.min((rear - front) / 2, Math.min(30L * TICKS, goal));
    }

    /**
     * Share of the normal speed for a train {@code eta} ticks (at the normal speed) from its next stop that would arrive
     * {@code gap} ticks after the train ahead: slow enough to arrive one target interval behind it, never below
     * {@link #MIN_PACE}.
     */
    static double pacing(long goal, long gap, double eta) {
        if (gap == UNKNOWN || gap >= goal || eta <= 0) {
            return 1;
        }
        return Math.clamp(eta / (eta + goal - gap), MIN_PACE, 1);
    }

    private static Directive eligible(Train train) {
        if (net.createtraincontrol.train.TrainTraction.clientSide(train) || train.manualTick || TrainMascon.session(train) != null
                || train.derailed || train.runtime.schedule == null || train.runtime.paused
                || !train.runtime.schedule.cyclic && !RailServices.managed(train.id)) {
            return null;
        }
        var directive = directives.get(train.id);
        if (directive == null || !directive.admin() && !directive.owner().equals(train.owner)) {
            return null;
        }
        var plan = DispatchPlans.assignedPlan(train.id);
        if (plan != null && !plan.outgoing().isEmpty() && !DispatchPlans.belongs(train.id, directive.route())) {
            return null;
        }
        return directive;
    }

    public static boolean samplesProtection(Train train, Level level) {
        return level instanceof ServerLevel && level.getGameTime() % 5 == 0 && watched.contains(train.id);
    }

    static DispatchPanel.Protection protection(UUID train, long gameTime) {
        var sample = protections.get(train);
        return sample == null || gameTime - sample.tick() > TICKS || !watched.contains(train)
            ? DispatchPanel.Protection.NONE : sample.value();
    }

    static DispatchPanel.Protection readProtection(Train train) {
        var state = TrainTraction.enabled() ? TrainTraction.state(train) : null;
        var protection = state == null ? null : state.protection;
        var ahead = protection == null ? TrainProtection.Ahead.NONE : protection.dispatchAhead();
        int ats = DispatchPanel.Protection.ATS_UNKNOWN;
        if (state != null && state.assembly != null && state.assembly.valid()) {
            ats = !state.ats ? DispatchPanel.Protection.ATS_ABSENT : !protection.guarded() ? DispatchPanel.Protection.ATS_OFF
                : TrainMascon.atsCutOut(train) ? DispatchPanel.Protection.ATS_CUT_OUT
                : protection.braking() ? DispatchPanel.Protection.ATS_BRAKING
                : state.potentialWatts > 0 ? DispatchPanel.Protection.ATS_READY
                : state.air.powerCut() ? DispatchPanel.Protection.TRACTION_AIR : DispatchPanel.Protection.TRACTION_OFF;
        }
        int aspect = ahead.signal();
        double distance = ahead.signalDistance();
        var marker = train.navigation.waitingForSignal;
        if (marker != null && marker.getFirst() != null && train.graph != null) {
            var signal = train.graph.getPoint(EdgePointType.SIGNAL, marker.getFirst());
            if (signal != null) {
                aspect = TrainProtection.signalAspect(signal, marker.getSecond());
                distance = train.navigation.distanceToSignal;
            }
        }
        boolean signalWait = marker != null && train.navigation.ticksWaitingForSignal > 0 && Math.abs(train.speed) < 1e-4;
        return new DispatchPanel.Protection(ats, limitKmh(protection == null ? Double.NaN : protection.limit()),
            limitKmh(ahead.nextLimit()), aspect, Double.isFinite(distance) && distance <= Integer.MAX_VALUE ? (int) Math.max(0, Math.round(distance)) : -1, signalWait);
    }

    private static int limitKmh(double limit) {
        return Double.isNaN(limit) ? DispatchPanel.Protection.UNKNOWN : Double.isInfinite(limit) ? DispatchPanel.Protection.LIFTED
            : (int) Math.round(limit * 72);
    }

    /** Called on the train's own tick thread. */
    public static void observe(Train train, Level level) {
        if (level instanceof ServerLevel) {
            RailServices.observe(train, level.getGameTime());
        }
        if (samplesProtection(train, level)) {
            protections.put(train.id, new ProtectionSample(level.getGameTime(), readProtection(train)));
        }
        var control = level instanceof ServerLevel ? eligible(train) : null;
        if (control == null) {
            if (!RailServices.managed(train.id) || train.currentStation == null) {
                visits.remove(train.id);
            }
            return;
        }
        var current = train.getCurrentStation();
        var visit = visits.get(train.id);
        if (visit == null || !visit.matches(control, train)) {
            var previous = visit;
            visit = new Visit(control, train);
            if (previous != null && previous.schedule == train.runtime.schedule) {
                visit.spacingDelay = previous.spacingDelay;
                visit.spacingHoldStart = previous.spacingHoldStart;
                visit.spacingHoldEnd = previous.spacingHoldEnd;
                visit.tick = previous.tick;
            }
            if (current != null && previous != null && current.id.equals(previous.station)) {
                visit.station = previous.station;
                visit.arrival = previous.arrival;
                visit.arrivedInService = previous.arrivedInService;
            } else if (previous != null && previous.schedule == train.runtime.schedule) {
                visit.approaching = previous.approaching;
            }
            visits.put(train.id, visit);
        }
        long observed = level.getGameTime();
        long elapsed = visit.tick == 0 ? 0 : Math.clamp(observed - visit.tick, 0, 20);
        double priorSpacing = visit.spacingDelay;
        if (elapsed > 0 && visit.spacingHoldStart != UNKNOWN) {
            visit.spacingDelay += Math.max(0, Math.min(observed, visit.spacingHoldEnd) - Math.max(visit.tick, visit.spacingHoldStart));
        }
        if (elapsed > 0 && visit.holding == HoldState.PRIORITY && current != null && current.id.equals(visit.station)) {
            visit.spacingDelay += elapsed;
        }
        if (current == null && elapsed > 0 && train.navigation.waitingForSignal == null && train.carriageWaitingForChunks == -1
                && Math.abs(train.speed) > 1e-5) {
            visit.spacingDelay += elapsed * (1 - visit.pace);
        }
        if (visit.spacingDelay != priorSpacing) {
            visit.saveSpacing(train.id);
        }
        visit.tick = observed;
        if (current == null) {
            if (visit.station != null && visit.call != null && Math.abs(train.speed) > 1e-5 && train.navigation.destination != null) {
                String headway = control.headway(visit.call, false);
                var key = control.key(headway);
                long tick = level.getGameTime();
                var departed = departures.compute(key, (ignored, previous) -> new Departure(train.id, tick,
                    previous == null || train.id.equals(previous.train()) ? UNKNOWN : tick - previous.tick()));
                visit.left = headway;
                visit.spacingHoldStart = visit.spacingHoldEnd = UNKNOWN;
                visit.leftTick = tick;
                visit.leftGap = departed.gap();
                visit.legDistance = -1;
                visit.legPace = 1;
                visit.legBlocked = false;
                visit.call = null;
            }
            if (visit.call == null) {
                visit.station = null;
            }
            visit.approaching = train.navigation.destination == null ? null : train.navigation.destination.id;
            visit.legBlocked |= train.navigation.waitingForSignal != null || train.carriageWaitingForChunks != -1
                || train.carriages.stream().anyMatch(carriage -> carriage.stalled);
            visit.holding = HoldState.NONE;
            return;
        }
        if (!inControlDimension(control, current)) {
            visits.remove(train.id);
            return;
        }
        if (!current.id.equals(visit.station)) {
            visit.priorityDeadline = visit.priorityRelease = UNKNOWN;
            visit.station = current.id;
            visit.arrival = level.getGameTime();
            visit.arrivedInService = current.id.equals(visit.approaching);
            visit.approaching = null;
            visit.call = null;
            visit.hold = null;
            visit.effectiveDwell = null;
            visit.spacingHoldStart = visit.spacingHoldEnd = UNKNOWN;
            visit.holding = HoldState.NONE;
        }
        if (control.stopped() && train.navigation.destination == null && Math.abs(train.speed) < 1e-4) {
            visit.holding = HoldState.STOPPED;
        } else if (visit.holding == HoldState.STOPPED) {
            visit.holding = HoldState.NONE;
        }
        if (train.runtime.state == ScheduleRuntime.State.PRE_TRANSIT) {
            int stationCall = RailServices.physical(control.route()) && RailServices.managed(train.id)
                ? RailServices.stationCall(train) : DispatchPlans.departureStop(train);
            var call = control.calls().get(stationCall);
            if (call != null) {
                if (visit.call == null || !visit.call.key().equals(call.key())) {
                    visit.hold = null;
                    visit.priorityDeadline = visit.priorityRelease = UNKNOWN;
                }
                visit.call = call;
            }
        }
        if (train.runtime.state == ScheduleRuntime.State.POST_TRANSIT) {
            Call call = control.calls().get(train.runtime.currentEntry);
            if (call != null && visit.call == null && (visit.arrivedInService || current.name.equals(call.station()))) {
                visit.call = call;
                if (!visit.arrivedInService) {
                    return;
                }
                long arrived = visit.arrival;
                if (visit.leftTick != UNKNOWN && !visit.legBlocked && visit.legPace > .99 && arrived > visit.leftTick) {
                    legs.merge(control.key(call.key()), (double) (arrived - visit.leftTick),
                        (old, sample) -> old * .7 + sample * .3);
                }
                for (String key : List.of(call.key(), control.headway(call, true))) {
                    arrivals.compute(control.key(key), (ignored, previous) -> new Departure(train.id, arrived,
                        previous == null || train.id.equals(previous.train()) ? UNKNOWN : arrived - previous.tick()));
                }
            }
        }
    }

    public static boolean hold(Train train, Level level) {
        if (level instanceof ServerLevel && DispatchPlans.beforeDeparture(train)) {
            return true;
        }
        if (level instanceof ServerLevel && RailServices.awaitingSchedulePublication(train)) {
            return true;
        }
        var control = level instanceof ServerLevel ? eligible(train) : null;
        var plan = DispatchPlans.assignedPlan(train.id);
        if (level instanceof ServerLevel && train.currentStation != null && plan != null && !plan.outgoing().isEmpty()
                && (DispatchPlans.departureStop(train) >= 0 || train.runtime.schedule != null
                    && train.runtime.state == ScheduleRuntime.State.POST_TRANSIT
                    && train.currentStation.equals(DispatchPlans.actualStopAt(train, train.runtime.currentEntry)))) {
            var visit = visits.get(train.id);
            if (control == null || visit == null || !visit.matches(control, train) || visit.call == null) {
                return true;
            }
        }
        var station = control == null ? null : train.getCurrentStation();
        if (station == null || !inControlDimension(control, station)) {
            return false;
        }
        boolean physical = control.powered() && RailServices.physical(control.route())
            && (DispatchPlans.route(train.id) == null || RailServices.managed(train.id));
        if (physical && (RailServices.awaitingStationObservation(train) || control.tripStamp() != RailServices.tripStamp(train.id)
                || !RailServices.mayControl(train.id, control.route()))) {
            return true;
        }
        var visit = visits.get(train.id);
        if (visit == null || !visit.matches(control, train)) {
            return control.stopped() || physical && RailServices.stationCall(train) >= 0;
        }
        if (control.stopped()) {
            visit.holding = HoldState.STOPPED;
            return true;
        }
        visit.holding = HoldState.NONE;
        if (physical && level instanceof ServerLevel server && RailServices.changeDestination(train, server)) {
            return true;
        }
        if (!control.powered() || visit.call == null || train.runtime.currentEntry < 0
                || train.runtime.currentEntry >= train.runtime.schedule.entries.size()
                || !(train.runtime.schedule.entries.get(train.runtime.currentEntry).instruction instanceof DestinationInstruction)) {
            return false;
        }
        if (forced(train)) {
            visit.priorityRelease = UNKNOWN;
            boolean single = physical && level instanceof ServerLevel server && RailServices.hold(train, server, visit.arrival, true);
            visit.holding = single ? HoldState.TIMED : HoldState.NONE;
            return single;
        }
        long now = level.getGameTime();
        var updatedCall = control.calls().getOrDefault(visit.call.entry(), visit.call);
        int normalDwell = control.dwell().getOrDefault(visit.call.key(), control.defaultDwell());
        if (visit.effectiveDwell == null) {
            visit.effectiveDwell = recoveredDwell(normalDwell, updatedCall.delay(), visit.spacingDelay);
            if (updatedCall.delay() != UNKNOWN && updatedCall.delay() < visit.spacingDelay) {
                // A punctual arrival or timetable slack has absorbed some of the previous spacing time.
                visit.spacingDelay = Math.max(0, updatedCall.delay());
                visit.saveSpacing(train.id);
            }
        }
        int dwell = Math.min(normalDwell, visit.effectiveDwell);
        // A higher train waiting at a signal for the block this train stands in cannot pass it: shorten the stop to the minimum.
        boolean blocking = DispatchPlans.blocksHigher(train);
        if (blocking) {
            dwell = Math.min(dwell, BLOCKING_DWELL);
        }
        String headway = control.headway(visit.call, false);
        int sequence = TrainBrakeRelease.dispatchDelay(train, dwell * TICKS);
        long dwellStart = visit.arrival + dwell * TICKS - sequence;
        long earliest = Math.max(now, dwellStart) + sequence;
        if (visit.hold == null || !visit.hold.matches(control.interval(), dwell)) {
            var prior = departures.get(control.key(headway));
            long extra = 0;
            if (!blocking && prior != null && !train.id.equals(prior.train())) {
                long predicted = control.now() + earliest - control.gameTick();
                long rear = predictionGap(control.departures().getOrDefault(headway, List.of()), train.id, predicted, false);
                extra = adjustment(control.interval(), earliest - prior.tick(), rear);
            }
            visit.hold = new DepartureHold(control.interval(), dwell, earliest + extra);
            visit.spacingHoldStart = extra > 0 ? earliest - sequence : UNKNOWN;
            visit.spacingHoldEnd = extra > 0 ? earliest + extra - sequence : UNKNOWN;
        }
        boolean waiting = now < Math.max(dwellStart, visit.hold.departure() - sequence);
        visit.priorityRelease = UNKNOWN;
        if (!waiting && (visit.priorityDeadline == UNKNOWN || now < visit.priorityDeadline)) {
            var priority = DispatchPlans.priorityHold(train).orElse(null);
            if (priority != null) {
                if (visit.priorityDeadline == UNKNOWN) {
                    visit.priorityDeadline = now + DispatchOvertakes.MAX_PRIORITY_WAIT;
                }
                visit.priorityRelease = Math.min(priority.release(), visit.priorityDeadline) + sequence;
                visit.holding = HoldState.PRIORITY;
                return true;
            }
        }
        if (!waiting && physical && level instanceof ServerLevel server) {
            waiting = RailServices.hold(train, server, visit.arrival, false);
        }
        visit.holding = waiting ? HoldState.TIMED
            : visit.priorityDeadline != UNKNOWN && now >= visit.priorityDeadline ? HoldState.PRIORITY_RELEASED : HoldState.NONE;
        return waiting;
    }

    private static boolean inControlDimension(Directive control, com.simibubi.create.content.trains.station.GlobalStation station) {
        var dimension = station.getBlockEntityDimension();
        if (dimension == null && station.edgeLocation != null) {
            var first = station.edgeLocation.getFirst().dimension;
            if (first == station.edgeLocation.getSecond().dimension) {
                dimension = first;
            }
        }
        return dimension != null && control.dimension().equals(dimension.location().toString());
    }

    /**
     * Scales the speed a train asks for between stations so that it reaches its next stop one target interval behind
     * the train ahead. The train ahead's arrival there is the measured one once it has arrived; until then this train's
     * departure gap stands for it. Signals, braking for the stop and the train's own limits still apply.
     */
    public static double pace(Train train, double requested, double target) {
        var control = eligible(train);
        var visit = visits.get(train.id);
        if (control == null || visit == null || !visit.matches(control, train) || !control.powered()
                || control.stopped() || train.navigation.destination == null || !inControlDimension(control, train.navigation.destination)
                || train.navigation.waitingForSignal != null || train.navigation.distanceToDestination < 48 || train.getCurrentStation() != null
                || Math.abs(target) + 1e-6 < Math.abs(requested) || Math.abs(target) < 1e-6 || visit.left == null) {
            if (visit != null) {
                visit.pace = 1;
            }
            return target;
        }
        var next = control.calls().get(train.runtime.currentEntry);
        double distance = train.navigation.distanceToDestination;
        if (visit.legDistance < 0) {
            visit.legDistance = Math.max(distance, 1);
        }
        // Time still to run at the normal pace: the measured leg time scaled by the distance left, or the
        // distance at the current speed request until the leg has been timed once.
        var leg = next == null ? null : legs.get(control.key(next.key()));
        double cruise = Math.max(Math.abs(target), Math.abs(train.speed));
        double eta = leg != null ? leg * Math.clamp(distance / visit.legDistance, 0, 1) : cruise <= 1e-4 ? 0 : distance / cruise;
        long gap = visit.leftGap;
        if (next != null) {
            var ahead = arrivals.get(control.key(control.headway(next, true)));
            long leaderLeft = visit.leftGap == UNKNOWN ? visit.leftTick - control.interval() : visit.leftTick - visit.leftGap;
            if (ahead != null && !train.id.equals(ahead.train()) && ahead.tick() > leaderLeft) {
                gap = visit.tick + (long) eta - ahead.tick();
            }
        }
        double goal = pacing(control.interval(), gap, eta);
        visit.pace += Math.clamp(goal - visit.pace, -.01, .01);
        visit.legPace = Math.min(visit.legPace, visit.pace);
        return target * visit.pace;
    }

    /** The last measured arrival interval at a stop, in ticks, or {@link #UNKNOWN}. */
    static long arrivalGap(UUID computer, UUID route, String stop) {
        var value = arrivals.get(new StopKey(computer, route, stop));
        return value == null ? UNKNOWN : value.gap();
    }

    /** Pace and hold state of a train, for the proving run. */
    static double[] state(UUID train) {
        var visit = visits.get(train);
        return visit == null ? new double[] {1, 0} : new double[] {visit.pace, visit.holding == HoldState.NONE ? 0 : 1};
    }
}
