package net.createtraincontrol.lcd.train;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import de.mrjulsen.crn.api.core.CallDirection;
import de.mrjulsen.crn.api.core.RailwayBackendApi;
import de.mrjulsen.crn.api.core.query.BoardQuery;
import de.mrjulsen.crn.api.core.ref.LineRef;
import de.mrjulsen.crn.api.core.ref.StationRef;
import de.mrjulsen.crn.api.core.snapshot.BoardEntry;
import de.mrjulsen.crn.api.core.snapshot.JourneySnapshot;
import de.mrjulsen.crn.api.core.snapshot.StopSnapshot;
import de.mrjulsen.mcdragonlib.util.DLColor;
import de.mrjulsen.mcdragonlib.util.time.DLTime;
import de.mrjulsen.mcdragonlib.util.time.DLTimeOfDay;
import de.mrjulsen.mcdragonlib.util.time.VanillaTimeSystem;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.createtraincontrol.compat.Mods;
import net.createtraincontrol.lcd.network.StationPayloads;
import net.createtraincontrol.train.dispatch.DispatchPlans;
import net.createtraincontrol.train.dispatch.LineDispatch;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.IntPredicate;

public final class StationBoards {
    // Enough for a concourse board listing a whole station; platform boards show fewer.
    private static final int MAX_ROWS = 20;
    /** Stations before this one that a board's train-position strip can show. */
    static final int APPROACH_STOPS = 3;
    /** Later stops of a departure, for a board's "for X, Y and Z" direction line. */
    static final int VIA_STOPS = 8;
    private static final int MAX_TARGETS = 128;
    private static final Map<String, Cached> CACHE = new LinkedHashMap<>();
    private static final Map<UUID, Window> REQUESTS = new HashMap<>();
    private static boolean reportedError;

    private record Cached(long tick, String json) {}

    private static final class Window {
        long started = System.nanoTime();
        int boards;
        int catalogs;
    }

    private StationBoards() {}

    private static boolean allow(ServerPlayer player, boolean catalog) {
        long now = System.nanoTime();
        var window = REQUESTS.computeIfAbsent(player.getUUID(), id -> new Window());
        if (now - window.started >= TimeUnit.SECONDS.toNanos(1)) {
            window.started = now;
            window.boards = window.catalogs = 0;
        }
        if (catalog) {
            if (window.catalogs >= 4) return false;
            window.catalogs++;
        } else {
            if (window.boards >= 16) return false;
            window.boards++;
        }
        return true;
    }

    public static boolean allowCatalog(ServerPlayer player) {
        return allow(player, true);
    }

    public static void catalog(ServerPlayer player, StationPayloads.CatalogRequest request) {
        if (!allow(player, true)) return;
        var options = new ArrayList<StationPayloads.Option>();
        String filter = request.filter().strip().toLowerCase(Locale.ROOT);
        try {
            if (!Mods.NAVIGATOR) {
                if (!request.byTag()) {
                    for (String name : TimetableBoards.stations()) {
                        if (name.toLowerCase(Locale.ROOT).contains(filter)) {
                            options.add(new StationPayloads.Option(new StationTarget("name", name).key(), name));
                        }
                    }
                }
            } else if (request.byTag()) {
                for (var tag : RailwayBackendApi.getAllStationTags()) {
                    String label = text(tag.getTagName().get());
                    if (label.toLowerCase(Locale.ROOT).contains(filter)) {
                        options.add(new StationPayloads.Option(new StationTarget("tag", tag.getId().toString()).key(), label));
                    }
                }
            } else {
                for (String name : RailwayBackendApi.getKnownStations()) {
                    if (!name.isBlank() && name.length() <= StationTarget.MAX_NAME && name.toLowerCase(Locale.ROOT).contains(filter)) {
                        options.add(new StationPayloads.Option(new StationTarget("name", name).key(), name));
                    }
                }
            }
            options.sort(Comparator.comparing(StationPayloads.Option::label, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(StationPayloads.Option::key));
        } catch (RuntimeException | LinkageError error) {
            report(error);
            options.clear();
        }
        PacketDistributor.sendToPlayer(player, new StationPayloads.Catalog(request.request(),
                options.subList(0, Math.min(options.size(), StationPayloads.MAX_OPTIONS)), options.size() > StationPayloads.MAX_OPTIONS));
    }

    public static void request(ServerPlayer player, StationPayloads.BoardRequest request) {
        if (!allow(player, false)) return;
        StationTarget target = StationTarget.parse(request.key());
        if (target == null || !target.configured()) return;
        long tick = player.getServer().overworld().getGameTime();
        var cached = CACHE.get(target.key());
        if (cached == null || tick - cached.tick() >= 20) {
            var names = StationNames.get(player.getServer());
            var board = Mods.NAVIGATOR ? load(target, names)
                : TimetableBoards.load(target, names, player.getServer().overworld().getDayTime());
            cached = new Cached(tick, board.toString());
            if (CACHE.size() >= MAX_TARGETS) CACHE.remove(CACHE.keySet().iterator().next());
            CACHE.put(target.key(), cached);
        }
        PacketDistributor.sendToPlayer(player, new StationPayloads.Board(target.key(), cached.json()));
    }

    public static JsonObject load(StationTarget target, StationNames names) {
        long now = 0;
        String label = target.value();
        if (!target.configured()) return snapshot(target, label, now, "unconfigured", List.of(), names);
        try {
            now = RailwayBackendApi.getCurrentTime();
            if (!RailwayBackendApi.isActive()) return snapshot(target, label, now, "inactive", List.of(), names);
            var query = BoardQuery.defaults().withDuplicates(true).withCancelled(true).withoutDivertedAway(true);
            long at = now;
            java.util.function.Predicate<BoardEntry> late = entry -> entry.visitState() != de.mrjulsen.crn.api.core.StopVisitState.PASSED
                && entry.realtime().departure() >= 0 && entry.realtime().departure() < at;
            List<BoardEntry> entries;
            if (target.kind().equals("tag")) {
                var tag = RailwayBackendApi.getStationTag(UUID.fromString(target.value())).orElse(null);
                if (tag == null) return snapshot(target, label, now, "missing", List.of(), names);
                label = tag.getTagName().get();
                java.util.function.Predicate<BoardEntry> here = entry -> target.matchesPlatform(entry.platform());
                entries = withLate(RailwayBackendApi.getBoard(tag, query.from(now).matching(here)),
                    RailwayBackendApi.getBoard(tag, query.matching(here.and(late))));
            } else {
                if (!RailwayBackendApi.getKnownStations().contains(target.value())) return snapshot(target, label, now, "missing", List.of(), names);
                java.util.function.Predicate<BoardEntry> here = entry -> entry.station().name().equals(target.value())
                    && target.matchesPlatform(entry.platform());
                entries = withLate(RailwayBackendApi.getBoard(target.value(), query.from(now).matching(here)),
                    RailwayBackendApi.getBoard(target.value(), query.matching(here.and(late))));
            }
            return snapshot(target, label, now, "ok", entries, names);
        } catch (RuntimeException | LinkageError error) {
            report(error);
            return snapshot(target, label, now, "error", List.of(), names);
        }
    }

    public static List<BoardEntry> departures(List<BoardEntry> entries) {
        return departures(entries, entry -> entry.realtime().departure());
    }

    private static List<BoardEntry> departures(List<BoardEntry> entries, java.util.function.ToLongFunction<BoardEntry> departure) {
        var seen = new HashSet<UUID>();
        return entries.stream().filter(entry -> departure.applyAsLong(entry) >= 0)
                .sorted(Comparator.comparingLong(departure).thenComparing(BoardEntry::trainId))
                .filter(entry -> seen.add(entry.trainId())).limit(MAX_ROWS).toList();
    }

    /**
     * {@code stationNames} holds the spellings of the stations this board names, keyed by the text the board uses for
     * them (a tagged station appears under its tag name). Only stations with a spelling are listed. A row's
     * {@code destination} is the schedule's own text where it sets one, and {@code direction} the stations the
     * schedule signs the train as heading towards, both as {@link ScheduleSigns} reads them at this stop.
     */
    public static JsonObject snapshot(StationTarget target, String label, long now, String status, List<BoardEntry> entries,
            StationNames names) {
        var result = new JsonObject();
        var identity = new JsonObject();
        identity.addProperty("key", target.key());
        identity.addProperty("label", text(label));
        identity.addProperty("platform", target.platform());
        result.add("target", identity);
        result.addProperty("now", now);
        result.addProperty("status", status);
        var rows = new JsonArray();
        result.add("entries", rows);
        var spelled = new JsonObject();
        result.add("stationNames", spelled);
        // A tag has no station name of its own: its board takes the spellings of the tagged station the trains call at.
        var shown = departures(entries.stream().filter(entry -> target.matchesPlatform(entry.platform())
            && (!target.kind().equals("name") || target.value().equals(entry.station().name()))
            && passengerDeparture(entry))
            .toList(), entry -> departureTick(entry, now));
        var here = target.kind().equals("name") ? target.value() : shown.isEmpty() ? null : name(shown.get(0).station());
        if (!names.of(here).isEmpty()) spelled.add(text(label), names.of(here).json());
        for (var entry : shown) {
            var row = new JsonObject();
            var stations = new LinkedHashMap<String, String>();
            var train = Create.RAILWAYS.trains.get(entry.trainId());
            var journey = train == null || entry.isCancelled() ? null : journey(train.id);
            int call = callIndex(journey, entry.entryIndex(), entry.station());
            var signs = signs(entry);
            var configured = net.createtraincontrol.train.dispatch.RailServices.upcoming(entry.trainId(), entry.entryIndex(), entry.category().id(), entry.line().id());
            boolean customDestination = configured != null && !configured.destination().isEmpty();
            String destination = destinationText(entry, signs, configured);
            stations.put(destination, !customDestination && signs.destination() == null ? name(entry.destination()) : destination);
            signs.directionStations().forEach(station -> stations.putIfAbsent(text(station), station));
            row.addProperty("trainId", entry.trainId().toString());
            row.addProperty("name", text(entry.trainName()));
            row.addProperty("destination", destination);
            row.addProperty("direction", signs.direction());
            var service = entry.category();
            boolean customService = configured != null && configured.id() != null;
            int color = customService ? 0xff000000 | configured.color() : service.toNbt().getInt("Color");
            row.addProperty("service", customService ? text(configured.name()) : service.isKnown() ? text(service.name()) : null);
            row.addProperty("serviceColor", color >>> 24 == 0 ? null : String.format(Locale.ROOT, "#%08x", (color << 8) | (color >>> 24)));
            // a type set in the dispatch plans: boards show its colours as set instead of picking their own
            row.addProperty("serviceColorSet", customService);
            row.addProperty("serviceLedColor", customService && configured.ledColor() >= 0
                ? String.format(Locale.ROOT, "#%06x", configured.ledColor()) : null);
            row.addProperty("platform", text(entry.platform()));
            row.add("line", line(entry.line()));
            if (entry.carriageCount() > 0) row.addProperty("carriages", entry.carriageCount());
            else row.add("carriages", null);
            var via = new JsonArray();
            for (var stop : publicStopovers(entry, train, journey, call)) {
                if (via.size() >= VIA_STOPS) break;
                if (stop != null && stop.isKnown()) {
                    via.add(text(stop.displayName()));
                    stations.put(text(stop.displayName()), name(stop));
                }
            }
            row.add("via", via);
            var approachNames = new HashMap<String, String>();
            var approach = approach(train, journey, call, approachNames);
            row.add("approach", approach);
            if (approach != null) {
                for (var station : approach.getAsJsonArray("stations")) stations.put(station.getAsString(), approachNames.get(station.getAsString()));
            }
            long scheduled = LineDispatch.boardDeparture(train, entry.entryIndex(), entry.scheduled().arrival(), entry.scheduled().departure(), false, now);
            long estimated = departureTick(entry, now);
            row.addProperty("scheduledTime", time(scheduled));
            row.addProperty("departureTime", time(estimated));
            row.addProperty("departureTick", estimated);
            // where the train is for this call: standing at the platform, or on the last stretch in (from the station
            // before, or from the last train detector on the way, as the approach broadcast starts)
            boolean standing = train != null && train.getCurrentStation() != null && !entry.isCancelled()
                && (entry.visitState() == de.mrjulsen.crn.api.core.StopVisitState.CURRENT || train.getCurrentStation().name.equals(entry.station().name()));
            row.addProperty("standing", standing);
            row.addProperty("leaving", standing && net.createtraincontrol.announce.TrainBroadcasts.leavingSoon(train));
            row.addProperty("arriving", !standing && approach != null && approach.get("position").getAsDouble() == 0.5
                && arriving(net.createtraincontrol.announce.TrainBroadcasts.lastStretch(train.id), entry.station()));
            row.addProperty("cancelled", entry.isCancelled());
            row.addProperty("delayed", scheduled >= 0 && estimated > scheduled && (entry.isDelayed(CallDirection.DEPARTURE) || estimated - scheduled >= 20));
            rows.add(row);
            var added = new ArrayList<String>();
            stations.forEach((shownAs, name) -> {
                if (!spelled.has(shownAs) && !names.of(name).isEmpty()) {
                    spelled.add(shownAs, names.of(name).json());
                    added.add(shownAs);
                }
            });
            if (result.toString().getBytes(StandardCharsets.UTF_8).length > StationPayloads.MAX_JSON) {
                rows.remove(rows.size() - 1);
                added.forEach(spelled::remove);
                break;
            }
        }
        return result;
    }

    private static String destinationText(BoardEntry entry, ScheduleSigns.Signs signs, net.createtraincontrol.train.dispatch.RailServices.Sign configured) {
        boolean custom = configured != null && !configured.destination().isEmpty();
        return text(custom ? configured.destination() : signs.destination() == null ? entry.destinationText() : signs.destination());
    }

    /** What the station board knows of a train's call at a station: whether it ends its section there, and where its next departure from there goes ("" if unknown). */
    public record Call(boolean terminus, String departingDestination) { }

    /** The call of {@code train} at the station named {@code station} that is current or next; null when Navigator is inactive, incompatible, or has none. */
    public static Call call(Train train, String station) {
        try {
            if (!Mods.NAVIGATOR || train == null || !RailwayBackendApi.isActive()) return null;
            long now = RailwayBackendApi.getCurrentTime();
            // From a while back so a train already standing (arrival past) is still listed.
            var query = BoardQuery.defaults().from(Math.max(0, now - 1200)).withDuplicates(true).withoutDivertedAway(true)
                .matching(entry -> entry.trainId().equals(train.id) && entry.station().name().equals(station));
            return call(RailwayBackendApi.getBoard(station, query), train.id, station, now);
        } catch (RuntimeException | LinkageError error) {
            return null;
        }
    }

    /** Picks the entry of {@code train} at {@code station} nearest to {@code now}; at a terminus the next originating entry there gives the departure. */
    public static Call call(List<BoardEntry> entries, UUID train, String station, long now) {
        var mine = entries.stream().filter(entry -> entry.trainId().equals(train) && entry.station().name().equals(station)).toList();
        var current = mine.stream().min(Comparator.comparingLong(entry -> Math.abs(callTick(entry) - now))).orElse(null);
        if (current == null) return null;
        var departing = current;
        if (current.terminus() && !current.originating()) {
            departing = mine.stream().filter(entry -> entry != current && entry.originating() && callTick(entry) >= callTick(current))
                .min(Comparator.comparingLong(StationBoards::callTick)).orElse(null);
        }
        return new Call(current.terminus(), departing == null ? "" : destinationText(departing, signs(departing),
            net.createtraincontrol.train.dispatch.RailServices.upcoming(departing.trainId(), departing.entryIndex(), departing.category().id(), departing.line().id())));
    }

    private static long callTick(BoardEntry entry) {
        long departure = entry.realtime().departure();
        return departure >= 0 ? departure : entry.realtime().arrival();
    }

    private static boolean passengerDeparture(BoardEntry entry) {
        var train = Create.RAILWAYS.trains.get(entry.trainId());
        return !DispatchPlans.technicalStop(train, entry.entryIndex()) && !DispatchPlans.arrivalOnly(train, entry.entryIndex());
    }

    private static long departureTick(BoardEntry entry, long now) {
        long tick = LineDispatch.boardDeparture(Create.RAILWAYS.trains.get(entry.trainId()), entry.entryIndex(),
            entry.realtime().arrival(), entry.realtime().departure(), true, now);
        return notBefore(tick, entry, now);
    }

    /** A call the train has not left yet does not leave before now, however late its prediction has become. */
    static long notBefore(long tick, BoardEntry entry, long now) {
        return tick >= 0 && tick < now && entry.visitState() != de.mrjulsen.crn.api.core.StopVisitState.PASSED ? now : tick;
    }

    /**
     * The board's calls with the late ones put back. Asked for calls from now, Navigator rolls a call whose predicted
     * departure has already gone by on to the train's next cycle; so a late train still standing at the station before
     * (or on its way) dropped off the board, or showed a cycle later, until its prediction caught up. {@code late} are
     * the calls not yet passed whose departure is past: they take the place of their rolled copies.
     */
    static List<BoardEntry> withLate(List<BoardEntry> upcoming, List<BoardEntry> late) {
        if (late.isEmpty()) return upcoming;
        var out = new ArrayList<BoardEntry>(late);
        for (var entry : upcoming) {
            if (late.stream().noneMatch(call -> call.trainId().equals(entry.trainId()) && call.entryIndex() == entry.entryIndex())) out.add(entry);
        }
        return out;
    }

    /** What the train's schedule signs it as at the stop of this departure. */
    private static ScheduleSigns.Signs signs(BoardEntry entry) {
        var train = Create.RAILWAYS.trains.get(entry.trainId());
        var schedule = train == null ? null : train.runtime.getSchedule();
        int stop = entry.entryIndex();
        return schedule != null && stop >= 0 && stop < schedule.entries.size()
                && schedule.entries.get(stop).instruction instanceof DestinationInstruction
                ? ScheduleSigns.at(schedule, stop) : ScheduleSigns.Signs.NONE;
    }

    private static JsonObject line(LineRef line) {
        if (line == null || !line.isKnown() || !line.hasName()) return null;
        var result = new JsonObject();
        result.addProperty("name", text(line.name()));
        result.addProperty("color", color(line.color()));
        return result;
    }

    private static String color(DLColor color) {
        if (color == null || color.getAlpha() == 0) return null;
        return String.format(Locale.ROOT, "#%02x%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue(), color.getAlpha());
    }

    /** The Create station name behind a Navigator station, which a board may show under its tag name. */
    /** Whether the train is on the last stretch to {@code stop}'s station (see TrainBroadcasts#lastStretch). */
    private static boolean arriving(com.simibubi.create.content.trains.station.GlobalStation stretch, StationRef stop) {
        return stretch != null && stretch.name.equals(name(stop));
    }

    private static String name(StationRef station) {
        return station == null || !station.isKnown() ? null : station.name();
    }

    private static boolean same(StationRef a, StationRef b) {
        return a != null && b != null && a.isKnown() && b.isKnown() && a.name().equals(b.name())
            && (!a.hasTag() || !b.hasTag() || a.tagId().equals(b.tagId()))
            && java.util.Objects.equals(a.hasPlatform() ? a.platform() : null, b.hasPlatform() ? b.platform() : null);
    }

    private static JourneySnapshot journey(UUID train) {
        try {
            return RailwayBackendApi.getJourney(train).map(StationBoards::shown).orElse(null);
        } catch (RuntimeException | LinkageError error) {
            report(error);
            return null;
        }
    }

    /**
     * {@code journey} without its current stop when that is a station hidden from Navigator's boards (a signal box
     * without passengers): Navigator keeps it in while the train heads for or stands at it, which put its name in the
     * approach strip and, at the head of a section, hid where the section starts (its origin showed as a call).
     */
    public static JourneySnapshot shown(JourneySnapshot journey) {
        int current = journey.currentStopIndex();
        if (current < 0 || current >= journey.stops().size() || !hidden(journey.stops().get(current))) {
            return journey;
        }
        int order = journey.stops().get(current).stopIndex();
        java.util.function.UnaryOperator<List<StopSnapshot>> without = stops -> stops.stream().filter(stop -> stop.stopIndex() != order).toList();
        var sections = journey.sections().stream().map(section -> new de.mrjulsen.crn.api.core.snapshot.SectionSnapshot(
            section.index(), section.entryIndex(), section.line(), section.category(), section.origin(), section.destination(),
            without.apply(section.stops()), -1, section.usable(), section.defaultSection(), section.includesNextSectionStart())).toList();
        return new JourneySnapshot(journey.trainId(), journey.trainName(), journey.line(), journey.cyclic(), journey.totalDuration(),
            without.apply(journey.stops()), sections, -1, journey.currentSectionIndex());
    }

    private static boolean hidden(StopSnapshot stop) {
        var settings = de.mrjulsen.crn.data.settings.GlobalSettings.getInstance();
        return java.util.stream.Stream.of(stop.stationFilter(), name(stop.scheduledStation()), name(stop.station()))
            .anyMatch(name -> name != null && settings.isStationBlacklisted(name));
    }

    private static List<StationRef> publicStopovers(BoardEntry board, Train train, JourneySnapshot journey, int call) {
        if (DispatchPlans.stopAt(train, board.entryIndex()) == null) {
            return board.stopovers();
        }
        if (call < 0) {
            return List.of();
        }
        var stops = journey.stops();
        var result = new ArrayList<StationRef>();
        for (int distance = 1; distance < stops.size() && result.size() < VIA_STOPS; distance++) {
            var stop = stops.get((call + distance) % stops.size());
            if (!DispatchPlans.technicalStop(train, stop.entryIndex())) {
                result.add(stop.station());
            }
            if (DispatchPlans.turnback(train, stop.entryIndex())) {
                break;
            }
        }
        return result;
    }

    private static int callIndex(JourneySnapshot journey, int entry, StationRef station) {
        if (journey != null) {
            for (int i = 0; i < journey.stops().size(); i++) {
                var stop = journey.stops().get(i);
                if (stop.entryIndex() == entry && same(stop.station(), station)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static JsonObject approach(Train train, JourneySnapshot journey, int target, Map<String, String> names) {
        if (target < 0 || train.runtime.paused || train.derailed) {
            return null;
        }
        var stops = journey.stops();
        var runtime = train.runtime;
        var schedule = runtime.schedule;
        if (schedule == null || schedule.entries.isEmpty()) {
            return null;
        }
        var station = train.getCurrentStation();
        var destination = train.navigation.destination;
        // Still at a station while already set on its way (held for its departure broadcast, or waiting on a signal)
        // is still at that station: else the board put a train standing at the station before between the two.
        boolean atStop = station != null;
        int cursor = Math.min(runtime.currentEntry, schedule.entries.size());
        String activeStation;
        if (atStop) {
            if (runtime.state != ScheduleRuntime.State.POST_TRANSIT) {
                int size = schedule.entries.size();
                for (int i = 0; i < size; i++) {
                    cursor--;
                    if (cursor < 0) {
                        if (!schedule.cyclic) {
                            return null;
                        }
                        cursor = size - 1;
                    }
                    if (schedule.entries.get(cursor).instruction instanceof DestinationInstruction) {
                        break;
                    }
                }
            }
            activeStation = station.name;
        } else if (destination != null) {
            activeStation = destination.name;
        } else {
            return null;
        }
        int live = -1;
        for (int i = 0; i < stops.size(); i++) {
            var stop = stops.get(i);
            if (stop.entryIndex() == cursor && activeStation.equals(name(stop.station()))) {
                live = i;
                break;
            }
        }
        int heading = cursor;
        if (live < 0 && stops.stream().noneMatch(stop -> stop.entryIndex() == heading)) {
            // heading for or standing at a stop the boards do not show: the train is on its way to the next one shown
            atStop = false;
            for (int i = 0; i < stops.size(); i++) {
                int entry = stops.get(i).entryIndex();
                if (entry > cursor && (live < 0 || entry < stops.get(live).entryIndex())) live = i;
            }
            if (live < 0 && journey.cyclic() && !stops.isEmpty()) live = 0;
        }
        boolean managed = DispatchPlans.stopAt(train, stops.get(target).entryIndex()) != null;
        return routeApproach(stops.stream().map(StopSnapshot::station).toList(), target, journey.cyclic(), live, atStop,
            i -> !managed && journey.isOrigin(stops.get(i)),
            i -> managed ? DispatchPlans.turnback(train, stops.get(i).entryIndex()) : journey.isTerminus(stops.get(i)),
            i -> !DispatchPlans.technicalStop(train, stops.get(i).entryIndex()), !managed, names);
    }

    /** Indices are visits in the schedule, so the same platform on the return leg is a different stop. */
    static JsonObject routeApproach(List<StationRef> stops, int target, boolean cyclic, int live, boolean atStop,
            IntPredicate origin, IntPredicate terminal, IntPredicate passenger, boolean inferReversals, Map<String, String> names) {
        if (live < 0) {
            return null;
        }
        var previous = new JsonArray();
        var journeyNames = new HashMap<String, String>();
        int liveDistance = -1;
        int lastPublicDistance = 0;
        Double position = live == target && atStop ? 0.0 : null;
        for (int distance = 1; distance < stops.size() && previous.size() < APPROACH_STOPS; distance++) {
            int unwrapped = target - distance;
            if (unwrapped < 0 && !cyclic) {
                break;
            }
            int after = Math.floorMod(unwrapped + 1, stops.size());
            if (origin.test(after)) {
                break;
            }
            int index = Math.floorMod(unwrapped, stops.size());
            var stop = stops.get(index);
            if (name(stop) == null || same(stop, stops.get(target))) {
                break;
            }
            boolean end = terminal.test(index) || inferReversals && (cyclic || index > 0)
                && sameStation(stops.get(Math.floorMod(index - 1, stops.size())), stops.get(after));
            if (index == live) {
                // A train running towards the origin of this leg is still on the previous leg.
                if (end && !atStop) {
                    break;
                }
                liveDistance = distance;
            }
            if (passenger.test(index)) {
                String label = text(stop.displayName());
                previous.add(label);
                journeyNames.putIfAbsent(label, stop.name());
                if (atStop && liveDistance == distance) {
                    position = (double) previous.size();
                } else if (live == target || liveDistance >= lastPublicDistance && liveDistance < distance) {
                    if (position == null) {
                        position = previous.size() - .5;
                    }
                }
                lastPublicDistance = distance;
            }
            if (end) {
                break;
            }
        }
        if (previous.isEmpty() || position == null) {
            return null;
        }
        names.putAll(journeyNames);
        var result = new JsonObject();
        result.add("stations", previous);
        result.addProperty("position", position);
        return result;
    }

    private static boolean sameStation(StationRef a, StationRef b) {
        return name(a) != null && name(b) != null && (a.name().equals(b.name())
            || a.hasTag() && b.hasTag() && a.tagId().equals(b.tagId()));
    }

    private static String time(long ticks) {
        return ticks < 0 ? null : NavigatorTime.format(ticks);
    }

    /** On its own, as this class has to load without Navigator: the verifier looks DragonLib's time types up. */
    private static final class NavigatorTime {
        private static String format(long ticks) {
            var system = DLTime.defaultTimeSystem();
            var time = new DLTimeOfDay(DLTime.fromGameTicks(ticks, VanillaTimeSystem.INSTANCE), system);
            return String.format(Locale.ROOT, "%02d:%02d", (int) time.getHourOfDay(system), (int) time.getMinuteOfHour(system));
        }
    }

    private static String text(String value) {
        return value == null ? "" : value.substring(0, Math.min(value.length(), StationTarget.MAX_NAME));
    }

    private static void report(Throwable error) {
        if (!reportedError) LogUtils.getLogger().warn("CTCS LCD could not read Navigator station boards", error);
        reportedError = true;
    }

    public static void tick(ServerTickEvent.Post event) {
        long tick = event.getServer().overworld().getGameTime();
        CACHE.entrySet().removeIf(entry -> tick - entry.getValue().tick() >= 20);
        if (tick % 20 == 0) REQUESTS.keySet().removeIf(id -> event.getServer().getPlayerList().getPlayer(id) == null);
    }

    public static void stopped(ServerStoppedEvent event) {
        CACHE.clear();
        REQUESTS.clear();
        reportedError = false;
    }
}
