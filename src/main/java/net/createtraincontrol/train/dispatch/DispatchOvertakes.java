package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.station.GlobalStation;

import de.mrjulsen.crn.api.core.RailwayBackendApi;
import de.mrjulsen.crn.api.core.snapshot.StopSnapshot;
import net.createtraincontrol.train.SpeedLimitPoint;
import net.createtraincontrol.train.TrainBrakeRelease;
import net.createtraincontrol.train.TrainBraking;
import net.createtraincontrol.train.TrainMascon;
import net.createtraincontrol.train.TrainTraction;

/** Predicts whether a following train would reach shared, directed track before a local can clear it. */
final class DispatchOvertakes {
    private static final int CLEARANCE_TICKS = 5 * LineDispatch.TICKS;
    static final int MAX_PRIORITY_WAIT = 180 * LineDispatch.TICKS;
    private static final int MAX_CACHED_PATHS = 4096;
    private static final AtomicBoolean REPORTED_TIMING_ERROR = new AtomicBoolean();

    private record Request(UUID train, int station, boolean entering) { }
    private record Track(DispatchTracks.Key key, TrackGraph graph, int checksum, UUID from, UUID to, String dimension) { }
    private record PathCache(long tick, long revision, Map<Track, List<RailSectionGraph.Path>> values) { }
    private static volatile PathCache pathCache = new PathCache(0, -1, new ConcurrentHashMap<>());

    record Decision(UUID berth, long passing) {
        long release() {
            return passing + CLEARANCE_TICKS;
        }
    }
    private record Timing(Map<Integer, StopSnapshot> stops, long clock) {
        static final Timing UNKNOWN = new Timing(Map.of(), 0);

        long at(int index, boolean departure, long now) {
            var stop = stops.get(index + 1);
            if (stop == null || !stop.realtime().isKnown()) {
                return now;
            }
            long value = departure ? stop.realtime().departure() : stop.realtime().arrival();
            return now + Math.max(0, value - clock);
        }

        int runningTicks(int index) {
            var stop = stops.get(index + 1);
            return stop == null ? 0 : stop.legDurationTicks();
        }
    }
    private record Motion(double length, double initial, double acceleration, double braking, double peak,
                          double poweredDistance, double brakingDistance, double powering, double ticks) {
        double fraction(double distance) {
            if (distance <= poweredDistance) {
                return (Math.sqrt(initial * initial + 2 * acceleration * Math.max(0, distance)) - initial) / acceleration / ticks;
            }
            if (distance >= length - brakingDistance) {
                double remaining = Math.sqrt(2 * braking * Math.max(0, length - distance)) / braking;
                return 1 - remaining / ticks;
            }
            return (powering + (distance - poweredDistance) / peak) / ticks;
        }
    }

    private record Leg(DispatchTracks.Key line, RailSectionGraph.Path path, GlobalStation from, GlobalStation to,
                       long start, long end, Motion motion) {
        double tick(RailSectionGraph.Range range, double position) {
            return atDistance(range.offset() + position - range.from());
        }

        double tickAt(RailSectionGraph.Point point) {
            double progress = path.progress(point);
            return progress < 0 ? Double.POSITIVE_INFINITY : atDistance(progress * path.length());
        }

        double atDistance(double distance) {
            return start + (end - start) * motion.fraction(Math.clamp(distance, 0, path.length()));
        }
    }
    private record Trip(List<Leg> legs, GlobalStation standing, RailSectionGraph.Point movingHead) {
        static final Trip EMPTY = new Trip(List.of(), null, null);
    }
    private record Departure(RailSectionGraph.Path incoming, List<Leg> legs, long arrival, long start, int length) { }

    private record Frame(long tick, Map<UUID, DispatchPlans.Binding> trains, Map<DispatchTracks.Key, Integer> dwell,
                         Map<Track, List<RailSectionGraph.Path>> paths, Map<UUID, Timing> timings,
                         Map<UUID, Trip> trips, Map<Request, Optional<Decision>> decisions) {
        Frame(long tick, Map<UUID, DispatchPlans.Binding> trains, Map<DispatchTracks.Key, Integer> dwell,
              Map<Track, List<RailSectionGraph.Path>> paths) {
            this(tick, trains, dwell, paths, new ConcurrentHashMap<>(), new ConcurrentHashMap<>(), new ConcurrentHashMap<>());
        }
    }
    private static volatile Frame published = new Frame(0, Map.of(), Map.of(), Map.of());

    private DispatchOvertakes() { }

    static void publish(Map<UUID, DispatchPlans.Binding> bindings, DispatchData dispatch) {
        var dwell = new HashMap<DispatchTracks.Key, Integer>();
        dispatch.lines.values().stream().filter(line -> line.route != null)
            .forEach(line -> dwell.put(DispatchTracks.Key.of(line), line.defaultDwell));
        long tick = DispatchTracks.gameTick();
        long revision = DispatchTracks.layoutRevision();
        var cache = pathCache;
        if (revision != cache.revision() || tick < cache.tick() || tick - cache.tick() >= 20) {
            cache = new PathCache(tick, revision, new ConcurrentHashMap<>());
            pathCache = cache;
        }
        published = new Frame(tick, bindings, Map.copyOf(dwell), cache.values());
    }

    static void clear() {
        pathCache = new PathCache(0, -1, new ConcurrentHashMap<>());
        published = new Frame(0, Map.of(), Map.of(), Map.of());
        REPORTED_TIMING_ERROR.set(false);
    }

    static Optional<UUID> refuge(Train train, int index, boolean entering) {
        return decision(train, index, entering).map(Decision::berth);
    }

    static Optional<Decision> decision(Train train, int index, boolean entering) {
        var frame = published;
        var binding = frame.trains().get(train.id);
        if (binding == null || !binding.active() || !binding.compiled() || train.graph == null) {
            return Optional.empty();
        }
        return frame.decisions().computeIfAbsent(new Request(train.id, index, entering), ignored ->
            refuge(frame, train, binding, index, entering));
    }

    private static Optional<Decision> refuge(Frame frame, Train train, DispatchPlans.Binding binding, int index, boolean entering) {
        var plan = binding.plan();
        int prior = Math.floorMod(index - 1, plan.stops().size());
        var line = plan.controller(prior);
        UUID station = plan.stops().get(index);
        boolean terminal = plan.turnbacks().contains(index);
        var own = entering ? null : train.getCurrentStation();
        var refuges = DispatchPlatforms.shelters(train, line, station);
        if (!DispatchPlatforms.controlled(line, station) || (entering ? terminal : own == null || !terminal && !refuges.contains(own))) {
            return Optional.empty();
        }
        var berths = entering ? refuges : List.of(own);
        if (berths.isEmpty()) {
            return Optional.empty();
        }
        var tracks = DispatchPlatforms.overtakingTracks(train, line, station, terminal);
        if (tracks.isEmpty()) {
            return Optional.empty();
        }
        for (var berth : berths) {
            if (entering && !DispatchPlatforms.available(train, berth)) {
                continue;
            }
            var independent = tracks.stream().filter(other -> DispatchPlatforms.independent(train, berth, other)).toList();
            if (independent.isEmpty()) {
                continue;
            }
            var departure = departure(frame, train, binding, index, berth, entering);
            if (departure == null || departure.legs().isEmpty()
                    || entering && independent.stream().noneMatch(through -> fits(frame, train, binding, prior, departure.incoming(), through))) {
                continue;
            }
            double lastPassage = Double.NEGATIVE_INFINITY;
            for (var candidate : frame.trains().entrySet()) {
                var other = candidate.getValue();
                if (!other.active() || !other.compiled() || other.plan().priority() <= plan.priority()
                        || !other.plan().home().equals(line) && !other.plan().outgoing().containsValue(line)) {
                    continue;
                }
                var express = Create.RAILWAYS.trains.get(candidate.getKey());
                if (express == null || express.graph != train.graph || express.derailed || express.runtime.paused
                        || express.manualTick || TrainMascon.session(express) != null) {
                    continue;
                }
                var trip = frame.trips().computeIfAbsent(express.id, ignored -> trip(frame, express, other));
                if (!plan.turnbacks().isEmpty() && ahead(departure, trip)) {
                    continue;
                }
                long ready = entering ? departure.arrival() : departure.start();
                for (double passing : passages(frame, trip, express, line, other.dimension(), station, berth, independent, terminal)) {
                    if (passing + CLEARANCE_TICKS >= ready && conflicts(departure, trip, passing)) {
                        lastPassage = Math.max(lastPassage, passing);
                        break; // A later lap by this same train does not extend the hold.
                    }
                }
            }
            if (Double.isFinite(lastPassage)) {
                return Optional.of(new Decision(berth.id, (long) Math.ceil(lastPassage)));
            }
        }
        return Optional.empty();
    }

    private static Departure departure(Frame frame, Train train, DispatchPlans.Binding binding, int index,
                                       GlobalStation berth, boolean entering) {
        var plan = binding.plan();
        var timings = timing(frame, train.id);
        long start = frame.tick() + TrainBrakeRelease.dispatchDelay(train, dwell(frame, train, plan.controller(index), index));
        long arrival = start;
        RailSectionGraph.Path inbound = null;
        if (entering) {
            int prior = Math.floorMod(index - 1, plan.stops().size());
            var here = train.getCurrentStation();
            UUID origin = here == null ? plan.stops().get(prior) : here.id;
            inbound = path(frame, train, plan.controller(prior), origin, berth.id, binding.dimension(), null, plan.reverses().contains(prior));
            if (inbound == null) {
                return null;
            }
            arrival += duration(motion(train, inbound, train.speed, frame.tick()), timings.runningTicks(index));
            start = arrival + dwell(frame, train, plan.controller(index), index);
        }
        long ready = start;
        var legs = new ArrayList<Leg>();
        UUID from = berth.id;
        RailSectionGraph.Path leading = inbound;
        for (int offset = 0; offset < plan.stops().size() - 1; offset++) {
            int before = (index + offset) % plan.stops().size();
            int next = (before + 1) % plan.stops().size();
            UUID to = plan.stops().get(next);
            var refuge = plan.turnbacks().contains(next) ? null : nextRefuge(frame, train, binding, before, next, from, leading, start);
            var section = refuge != null ? refuge
                : path(frame, train, plan.controller(before), from, to, binding.dimension(), leading, plan.reverses().contains(before));
            if (section == null) {
                break;
            }
            var motion = motion(train, section, 0, frame.tick());
            long end = start + duration(motion, timings.runningTicks(next));
            legs.add(new Leg(plan.controller(before), section, station(train, from), station(train, to), start, end, motion));
            if (plan.turnbacks().contains(next) || refuge != null) {
                break;
            }
            start = end + dwell(frame, train, plan.controller(next), next);
            from = to;
            leading = section;
        }
        return new Departure(inbound, legs, arrival, ready, train.getTotalLength());
    }

    private static boolean fits(Frame frame, Train train, DispatchPlans.Binding binding, int before,
                                RailSectionGraph.Path siding, GlobalStation through) {
        var plan = binding.plan();
        var at = train.getCurrentStation();
        UUID from = at == null ? plan.stops().get(before) : at.id;
        var direct = path(frame, train, plan.controller(before), from, through.id, binding.dimension(), null, plan.reverses().contains(before));
        return direct != null && siding.length() - commonEnd(siding, direct) >= train.getTotalLength();
    }

    private static RailSectionGraph.Path nextRefuge(Frame frame, Train train, DispatchPlans.Binding binding, int before,
                                                   int index, UUID origin, RailSectionGraph.Path prior, long start) {
        var plan = binding.plan();
        var inbound = plan.controller(before);
        UUID stop = plan.stops().get(index);
        UUID onward = plan.stops().get((index + 1) % plan.stops().size());
        var tracks = DispatchPlatforms.overtakingTracks(train, inbound, stop, false);
        for (var berth : DispatchPlatforms.refuges(train, inbound, stop)) {
            if (!DispatchPlatforms.connectedFrom(train, berth, plan.controller(index), onward, binding.dimension(), plan.reverses().contains(index))) {
                continue;
            }
            var reachable = path(frame, train, inbound, origin, berth.id, binding.dimension(), prior, plan.reverses().contains(before));
            if (reachable == null || !DispatchPlatforms.availableBy(train, berth, start - frame.tick()
                    + duration(motion(train, reachable, 0, frame.tick()), timing(frame, train.id).runningTicks(index)))) {
                continue;
            }
            for (var through : tracks) {
                if (!DispatchPlatforms.independent(train, berth, through)) {
                    continue;
                }
                var direct = path(frame, train, inbound, origin, through.id, binding.dimension(), prior, plan.reverses().contains(before));
                if (direct != null && reachable.length() - commonEnd(reachable, direct) >= train.getTotalLength()) {
                    return reachable;
                }
            }
        }
        return null;
    }

    /** Distance along the siding to the last point it shares with the through path. */
    private static double commonEnd(RailSectionGraph.Path siding, RailSectionGraph.Path through) {
        double last = 0;
        for (var entry : siding.ranges().entrySet()) {
            var range = entry.getValue();
            var common = through.ranges().get(entry.getKey());
            if (common != null && Math.min(range.to(), common.to()) > Math.max(range.from(), common.from())) {
                last = Math.max(last, range.offset() + Math.min(range.to(), common.to()) - range.from());
            }
        }
        return last;
    }

    private static Trip trip(Frame frame, Train train, DispatchPlans.Binding binding) {
        var plan = binding.plan();
        var timings = timing(frame, train.id);
        int entries = plan.stops().size();
        var standing = train.getCurrentStation();
        var destination = train.navigation.destination;
        RailSectionGraph.Point head = null;
        RailSectionGraph.Path previous = null;
        var legs = new ArrayList<Leg>();
        int fromIndex;
        UUID from;
        long time = frame.tick();
        if (destination != null) {
            int next = train.runtime.currentEntry - 1;
            if (next < 0 || next >= entries) {
                return Trip.EMPTY;
            }
            int before = Math.floorMod(next - 1, entries);
            head = RailSectionGraph.train(train, frame.tick()).head();
            var targets = DispatchTracks.points(train.graph, destination).stream()
                .filter(point -> destination.canApproachFrom(point.edge().node2)).toList();
            var running = RailSectionGraph.runningPath(train, head, targets);
            if (running == null) {
                return Trip.EMPTY;
            }
            var motion = motion(train, running, train.speed, frame.tick());
            long freeFlowArrival = time + duration(motion, 0);
            long forecast = timings.at(next, false, time);
            // If Navigator has no useful signal-delay estimate yet, let a stationary wait grow in the forecast.
            long heldAtSignal = train.navigation.waitingForSignal != null && Math.abs(train.speed) < .01
                ? train.navigation.ticksWaitingForSignal : 0;
            long arrival = Math.max(forecast, freeFlowArrival + heldAtSignal);
            // A train already running covers the line at its own pace: the slack Navigator expects (a stop at the
            // destination, a platform still occupied) belongs to the end of the leg, not to every block of it.
            boolean moving = Math.abs(train.speed) >= .01 && heldAtSignal == 0;
            legs.add(new Leg(plan.controller(before), running, null, destination, time + heldAtSignal,
                moving ? freeFlowArrival : arrival, motion));
            time = Math.max(arrival + dwell(frame, train, plan.controller(next), next), timings.at(next, true, frame.tick()));
            fromIndex = next;
            from = destination.id;
            previous = running;
        } else {
            int entry = train.runtime.state == ScheduleRuntime.State.POST_TRANSIT ? train.runtime.currentEntry : DispatchPlans.departureStop(train);
            if (standing == null || entry < 1 || entry > entries) {
                return Trip.EMPTY;
            }
            fromIndex = entry - 1;
            from = standing.id;
            time = Math.max(LineDispatch.forecastDeparture(train, entry, time, frame.dwell().getOrDefault(plan.controller(fromIndex), 0)),
                timings.at(fromIndex, true, frame.tick()));
        }
        int count = entries - legs.size();
        for (int step = 0; step < count; step++) {
            int next = (fromIndex + 1) % entries;
            UUID to = plan.stops().get(next);
            var section = path(frame, train, plan.controller(fromIndex), from, to, binding.dimension(), previous, plan.reverses().contains(fromIndex));
            if (section == null) {
                break;
            }
            var motion = motion(train, section, 0, frame.tick());
            long arrival = Math.max(time + duration(motion, timings.runningTicks(next)), timings.at(next, false, frame.tick()));
            legs.add(new Leg(plan.controller(fromIndex), section, station(train, from), station(train, to), time, arrival, motion));
            time = Math.max(arrival + dwell(frame, train, plan.controller(next), next), timings.at(next, true, frame.tick()));
            fromIndex = next;
            from = to;
            previous = section;
        }
        return new Trip(List.copyOf(legs), destination == null ? standing : null, head);
    }

    private static List<Double> passages(Frame frame, Trip trip, Train express, DispatchTracks.Key line, String dimension,
                                        UUID station, GlobalStation berth, List<GlobalStation> independent, boolean terminal) {
        var times = new ArrayList<Double>();
        String group = DispatchTracks.stationGroup(station);
        for (int i = 0; i < trip.legs().size(); i++) {
            var leg = trip.legs().get(i);
            if (!line.equals(leg.line()) && (i + 1 >= trip.legs().size() || !line.equals(trip.legs().get(i + 1).line()))) {
                continue;
            }
            boolean stopsHere = leg.to() != null && DispatchTracks.stationGroup(leg.to().id).equals(group);
            boolean standsHere = i == 0 && trip.standing() != null && DispatchTracks.stationGroup(trip.standing().id).equals(group);
            if (stopsHere || standsHere) {
                var leaving = standsHere ? leg : i + 1 < trip.legs().size() ? trip.legs().get(i + 1) : null;
                if (leaving != null && canPassOnPlatform(frame, express, leg, leaving, berth, dimension, standsHere)) {
                    times.add((double) leaving.start());
                }
            }
            // A booked stop clears after departure. An express skipping the station clears
            // according to its actual or forecast path, even when that path uses a spare track.
            if (!terminal && !stopsHere && !standsHere && line.equals(leg.line())) {
                for (var through : independent) {
                    for (var point : DispatchTracks.points(express.graph, through)) {
                        double time = leg.tickAt(point);
                        if (Double.isFinite(time)) {
                            times.add(time);
                        }
                    }
                }
            }
        }
        times.sort(Double::compare);
        return times;
    }

    private static boolean canPassOnPlatform(Frame frame, Train express, Leg arriving, Leg leaving, GlobalStation berth,
                                             String dimension, boolean standing) {
        var booked = standing ? arriving.from() : arriving.to();
        if (booked == null) {
            return false;
        }
        var fixed = standing || arriving.from() == null ? booked : null;
        var platforms = fixed == null ? DispatchPlatforms.platforms(express, arriving.line(), booked.id, 0) : List.of(fixed);
        for (var platform : platforms) {
            if (!DispatchPlatforms.independent(express, berth, platform)
                    || fixed == null && !DispatchPlatforms.available(express, platform)) {
                continue;
            }
            if (fixed == null && paths(frame, express, arriving.line(), arriving.from().id, platform.id, dimension)
                    .stream().noneMatch(path -> path.entry().edge() == arriving.path().entry().edge())) {
                continue;
            }
            if (leaving.to() != null && path(frame, express, leaving.line(), platform.id, leaving.to().id, dimension, null, false) != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean ahead(Departure departure, Trip express) {
        var head = express.movingHead();
        if (head == null && express.standing() != null && !express.legs().isEmpty()) {
            // A parked train at a future stop may depart toward us and then turn around to follow.
            head = express.legs().getFirst().path().entry();
        }
        if (head == null) {
            return false;
        }
        if (departure.incoming() != null && departure.incoming().progress(head) >= 0) {
            return true;
        }
        for (var leg : departure.legs()) {
            if (leg.path().progress(head) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean conflicts(Departure departure, Trip express, double passing) {
        for (var local : departure.legs()) {
            for (var fast : express.legs()) {
                if (fast.end() >= passing && overlapsInTime(local, fast, passing, departure.length())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Compare both ends and the middle of each shared range using the acceleration and braking profiles. */
    private static boolean overlapsInTime(Leg local, Leg fast, double passing, int trainLength) {
        for (var shared : fast.path().ranges().entrySet()) {
            var a = local.path().ranges().get(shared.getKey());
            if (a == null) {
                continue;
            }
            var b = shared.getValue();
            double from = Math.max(a.from(), b.from());
            double to = Math.min(a.to(), b.to());
            if (to - from < .05 || fast.tick(b, to) < passing) {
                continue;
            }
            if (fast.tick(b, from) < passing) {
                double low = from;
                double high = to;
                for (int i = 0; i < 10; i++) {
                    double middle = (low + high) / 2;
                    if (fast.tick(b, middle) < passing) {
                        low = middle;
                    } else {
                        high = middle;
                    }
                }
                from = high;
            }
            for (double at : new double[] {from, (from + to) / 2, to}) {
                double clearance = a.offset() + at - a.from() + trainLength;
                double tail = local.atDistance(clearance);
                double beyond = clearance - local.path().length();
                if (beyond > 0) {
                    tail += Math.sqrt(2 * beyond / local.motion().acceleration());
                }
                if (wouldCatch(tail, fast.tick(b, at))) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean wouldCatch(double own, double priority) {
        return priority <= own + CLEARANCE_TICKS;
    }

    private static Timing timing(Frame frame, UUID train) {
        return frame.timings().computeIfAbsent(train, id -> {
            try {
                if (RailwayBackendApi.isActive()) {
                    var journey = RailwayBackendApi.getJourney(id).orElse(null);
                    if (journey != null) {
                        var stops = new HashMap<Integer, StopSnapshot>();
                        journey.stops().forEach(stop -> stops.put(stop.entryIndex(), stop));
                        return new Timing(Map.copyOf(stops), RailwayBackendApi.getCurrentTime());
                    }
                }
            } catch (LinkageError | RuntimeException error) {
                if (REPORTED_TIMING_ERROR.compareAndSet(false, true)) {
                    LogUtils.getLogger().warn("Using track and train estimates for overtaking: Navigator predictions failed", error);
                }
            }
            return Timing.UNKNOWN;
        });
    }

    private static int dwell(Frame frame, Train train, DispatchTracks.Key key, int index) {
        return Math.max(LineDispatch.forecastDwell(train, index + 1, frame.dwell().getOrDefault(key, 0)), 20);
    }

    private static long duration(Motion motion, int observed) {
        return Math.max(1, Math.max(observed, (long) Math.ceil(motion.ticks())));
    }

    private static Motion motion(Train train, RailSectionGraph.Path path, double initialSpeed, long now) {
        double cap = Math.max(.05, train.maxSpeed()) * LineDispatch.forecastPace(train);
        if (train.navigation.destination != null && path.progress(RailSectionGraph.train(train, now).head()) >= 0) {
            int limit = LineDispatch.protection(train.id, now).limit();
            if (limit > 0) {
                cap = Math.min(cap, limit / 72d);
            }
        }
        for (var range : path.ranges().values()) {
            var edge = range.edge();
            for (var point : edge.getEdgeData().getPoints()) {
                if (point instanceof SpeedLimitPoint sign && sign.governs(edge.node2)) {
                    double at = sign.getLocationOn(edge);
                    if (at >= range.from() && at <= range.to()) {
                        cap = Math.min(cap, sign.speed());
                    }
                }
            }
        }
        var first = path.entry();
        var last = path.exit();
        double y0 = first.edge().getPosition(path.graph(), first.distance() / first.edge().getLength()).y;
        double y1 = last.edge().getPosition(path.graph(), last.distance() / last.edge().getLength()).y;
        // A train without this mod's power runs as Create runs it, which knows neither grades nor curves.
        boolean managed = TrainTraction.managed(train);
        double grade = managed ? TrainBraking.GRADE * (y1 - y0) / path.length() : 0;
        if (managed && Math.abs(initialSpeed) > .01) {
            grade += TrainBraking.curveDrag(train, initialSpeed);
        }
        double powered = managed ? TrainTraction.drive(train, Math.min(cap, Math.abs(initialSpeed))) : train.acceleration();
        if (managed && powered <= 0) {
            powered = Math.min(train.acceleration(), 3d / (LineDispatch.TICKS * 72));
        }
        double acceleration = Math.max(.0005, powered - grade);
        double braking = Math.max(.0005, train.acceleration() + grade);
        double initial = Math.min(Math.min(Math.abs(initialSpeed), cap), Math.sqrt(2 * braking * path.length()));
        double peak = Math.min(cap, Math.sqrt((2 * path.length() + initial * initial / acceleration) / (1 / acceleration + 1 / braking)));
        double powering = Math.max(0, peak - initial) / acceleration;
        double brakingDistance = peak * peak / (2 * braking);
        double poweredDistance = (initial + peak) * powering / 2;
        double cruising = Math.max(0, path.length() - poweredDistance - brakingDistance) / peak;
        return new Motion(path.length(), initial, acceleration, braking, peak, poweredDistance, brakingDistance, powering,
            powering + cruising + peak / braking);
    }

    private static RailSectionGraph.Path path(Frame frame, Train train, DispatchTracks.Key key, UUID from, UUID to,
                                              String dimension, RailSectionGraph.Path prior, boolean reverse) {
        var paths = paths(frame, train, key, from, to, dimension);
        if (reverse) {
            var station = station(train, from);
            return paths.stream().filter(path -> station != null && !station.canApproachFrom(path.entry().edge().node2)).findFirst().orElse(null);
        }
        var continuation = prior == null ? null : paths.stream().filter(next -> RailSectionGraph.joins(prior, next)).findFirst().orElse(null);
        return continuation != null ? continuation : paths.isEmpty() ? null : paths.getFirst();
    }

    private static List<RailSectionGraph.Path> paths(Frame frame, Train train, DispatchTracks.Key key, UUID from, UUID to, String dimension) {
        var request = new Track(key, train.graph, train.graph.getChecksum(), from, to, dimension);
        var known = frame.paths().get(request);
        if (known != null) {
            return known;
        }
        if (frame.paths().size() >= MAX_CACHED_PATHS) {
            return DispatchTracks.forecastPaths(key, train.graph, from, to, dimension);
        }
        return frame.paths().computeIfAbsent(request, ignored -> DispatchTracks.forecastPaths(key, train.graph, from, to, dimension));
    }

    private static GlobalStation station(Train train, UUID id) {
        return train.graph.getPoint(EdgePointType.STATION, id);
    }
}
