package net.createtraincontrol.train.dispatch;

import com.google.gson.JsonObject;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import de.mrjulsen.crn.api.core.RailwayBackendApi;
import de.mrjulsen.crn.data.settings.GlobalSettings;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import net.createtraincontrol.compat.Mods;
import net.createtraincontrol.lcd.train.StationNames;
import net.minecraft.server.MinecraftServer;

/** Passenger information only. A choice is copied into the editor, never linked to the timetable. */
public final class SignRoutes {
    public record Choice(String key, String label, String data) {}
    record Stop(String name, String kana, String en, String number) {}
    private record Line(String key, String name, String label, int color, List<Stop> stops, boolean cyclic) {}

    // Recognise explicit station codes, never infer a number from a platform or a stop index.
    private static final String CODE = "([A-Za-z]{1,4})[ -]?([0-9]{1,4})";
    private static final Pattern PREFIX = Pattern.compile("^(?:[\\[（(【]?" + CODE + "(?:[\\]）)】]|\\s+))\\s*(.+)$");
    private static final Pattern SUFFIX = Pattern.compile("^(.+?)(?:\\s+|[\\[（(【])" + CODE + "[\\]）)】]?$");
    private record PatternKey(UUID route, List<Stop> stops, boolean cyclic) {}
    private final Map<PatternKey, Line> lines = new LinkedHashMap<>();
    private final StationNames names;
    private final Map<UUID, GlobalStation> stations;

    private SignRoutes(MinecraftServer server) {
        names = StationNames.get(server);
        stations = RailServices.stationIndex();
        if (!Mods.NAVIGATOR) {
            timetables();
            return;
        }
        var saved = DispatchData.get(server);
        var plans = DispatchPlans.get(server);
        var config = RailServices.signConfiguration();
        var routes = new LinkedHashMap<UUID, LineDispatch.Route>();
        // LineDispatch only refreshes its UI list while a dispatch computer exists.
        if (RailwayBackendApi.isActive()) {
            for (var line : RailwayBackendApi.getAllLines()) {
                if (line.line().isKnown()) {
                    int color = line.line().color() == null ? 0x36dcae : line.line().color().getAsARGB();
                    routes.put(line.id(), new LineDispatch.Route(line.id(), line.name(), color & 0xffffff));
                }
            }
        }
        for (var route : config.routes().values()) {
            routes.put(route.id(), new LineDispatch.Route(route.id(), route.name(), route.color()));
        }
        for (var route : routes.values()) {
            int before = lines.size();
            var line = saved.controller(route.id());
            var key = DispatchTracks.Key.of(route.id());
            if (line != null) {
                for (var plan : plans.definitions(line)) {
                    var stops = new ArrayList<Stop>();
                    for (int i = 0; i < plan.stops().size(); i++) {
                        if (!plan.technicalStops().contains(i) && plan.callsOn(i, key)) {
                            add(stops, plan.stops().get(i));
                        }
                    }
                    put("plan:" + plan.id(), route, (plan.service() + " " + plan.variant()).strip(), stops,
                            plan.turnbacks().isEmpty() && plan.outgoing().isEmpty());
                }
            }
            for (var pattern : config.patterns().values()) {
                var stops = new ArrayList<Stop>();
                boolean whole = true;
                for (var call : pattern.calls()) {
                    var physical = config.routes().get(call.route());
                    var service = config.services().get(call.service());
                    if (physical == null || !route.id().equals(physical.id())) {
                        whole = false;
                    } else if (service == null || service.passenger()) {
                        add(stops, call.station());
                    }
                }
                put("physical:" + route.id() + ":" + pattern.key(), route, pattern.name(), stops, whole && pattern.cyclic());
            }
            if (lines.size() == before && RailwayBackendApi.isActive() && !RailServices.physical(route.id())) {
                RailwayBackendApi.getLine(route.id()).ifPresent(definition -> {
                    for (var trainId : definition.trainIds().stream().sorted().limit(128).toList()) {
                        var journey = RailwayBackendApi.getJourney(trainId).orElse(null);
                        if (journey == null || journey.stops().size() > 512
                                || journey.sections().stream().anyMatch(section -> !route.id().equals(section.line().id()))) {
                            continue;
                        }
                        var stops = new ArrayList<Stop>();
                        var train = Create.RAILWAYS.trains.get(trainId);
                        for (var call : journey.stops()) {
                            var ref = call.station().isKnown() ? call.station() : call.scheduledStation();
                            if (ref.isKnown() && !DispatchPlans.technicalStop(train, call.entryIndex())
                                    && !hidden(call.stationFilter())) {
                                add(stops, ref.name(), ref.displayName());
                            }
                        }
                        put("navigator:" + route.id() + ":" + trainId, route, "", stops, journey.cyclic());
                    }
                });
            }
        }
    }

    /** Without Navigator there are no lines: the stops of the trains' Create timetables, for a line name to be typed in. */
    private void timetables() {
        for (var train : Create.RAILWAYS.trains.values()) {
            var schedule = train.runtime.getSchedule();
            if (schedule == null || schedule.entries.size() > 512) {
                continue;
            }
            var stops = new ArrayList<Stop>();
            for (int i = 0; i < schedule.entries.size(); i++) {
                if (schedule.entries.get(i).instruction instanceof DestinationInstruction destination
                        && !destination.getFilter().contains("*") && !DispatchPlans.technicalStop(train, i)) {
                    add(stops, destination.getFilter(), destination.getFilter());
                }
            }
            if (schedule.cyclic && stops.size() > 1 && stops.getFirst().equals(stops.getLast())) {
                stops.removeLast();
            }
            if (!stops.isEmpty()) {
                String label = train.name.getString() + "  " + stops.getFirst().name() + " → " + stops.getLast().name();
                lines.putIfAbsent(new PatternKey(null, stops, schedule.cyclic),
                        new Line("create:" + train.id, "", clean(label, 160), 0x36dcae, stops, schedule.cyclic));
            }
        }
    }

    private static boolean hidden(String raw) {
        return raw != null && Mods.NAVIGATOR && RailwayBackendApi.isActive() && GlobalSettings.getInstance().isStationBlacklisted(raw);
    }

    private void add(List<Stop> stops, UUID id) {
        var station = stations.get(id);
        if (station != null) {
            add(stops, station.name, DispatchTracks.stationLabel(station));
        }
    }

    private void add(List<Stop> stops, String raw, String label) {
        if (!hidden(raw) && !hidden(label)) {
            var spellings = names.of(raw);
            var stop = stop(raw, label, spellings.isEmpty() ? names.of(label) : spellings);
            if (!stop.name().isEmpty() && (stops.isEmpty() || !stops.getLast().equals(stop))) {
                stops.add(stop);
            }
        }
    }

    private static String clean(String value, int limit) {
        if (value == null) {
            return "";
        }
        String text = value.strip().replaceAll("\\p{Cc}", " ");
        return text.length() <= limit ? text : text.substring(0, Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit);
    }

    static Stop stop(String raw, String label, StationNames.Spellings spelling) {
        String name = clean(spelling.kanji(), 64);
        if (name.isBlank()) {
            name = clean(label == null || label.isBlank() ? raw : label, 64);
        }
        String number = "";
        for (String source : List.of(name, clean(label, 64), clean(raw, 64))) {
            var prefix = PREFIX.matcher(source);
            var suffix = SUFFIX.matcher(source);
            if (prefix.matches()) {
                number = prefix.group(1) + " " + prefix.group(2);
                if (source.equals(name)) {
                    name = prefix.group(3);
                }
                break;
            } else if (suffix.matches()) {
                number = suffix.group(2) + " " + suffix.group(3);
                if (source.equals(name)) {
                    name = suffix.group(1).strip();
                }
                break;
            }
        }
        return new Stop(name, clean(spelling.kana(), 64), clean(spelling.en(), 64), number);
    }

    private void put(String key, LineDispatch.Route route, String service, List<Stop> stops, boolean cyclic) {
        if (stops.isEmpty()) {
            return;
        }
        if (cyclic && stops.size() > 1 && stops.getFirst().equals(stops.getLast())) {
            stops.removeLast();
        }
        String name = clean(route.name(), 64);
        String label = name + "  " + service + "  " + stops.getFirst().name() + " → " + stops.getLast().name();
        lines.putIfAbsent(new PatternKey(route.id(), stops, cyclic),
                new Line(clean(key, 128), name, clean(label, 160), route.color(), stops, cyclic));
    }

    // Searches and page changes share one short-lived projection, never the server or its station objects.
    private static java.lang.ref.WeakReference<MinecraftServer> owner = new java.lang.ref.WeakReference<>(null);
    private static List<Line> cached = List.of();
    private static int expires;

    private static List<Line> catalog(MinecraftServer server) {
        if (owner.get() != server || server.getTickCount() >= expires) {
            var snapshot = new ArrayList<>(new SignRoutes(server).lines.values());
            if (System.getProperty("createtraincontrol.docShots", "").endsWith("station-sign.json")) {
                // Sample timetable for the documentation world, which has no trains.
                snapshot.add(new Line("sample", "高野線", "高野線  各停  橋本 → 林間田園都市", 0x8652ad,
                        List.of(new Stop("橋本", "はしもと", "Hashimoto", "NK 77"),
                                new Stop("御幸辻", "みゆきつじ", "Miyukitsuji", "NK 76"),
                                new Stop("林間田園都市", "りんかんでんえんとし", "Rinkanden’entoshi", "NK 75")), false));
            }
            cached = List.copyOf(snapshot);
            owner = new java.lang.ref.WeakReference<>(server);
            expires = server.getTickCount() + 20;
        }
        return cached;
    }

    public static List<Choice> find(MinecraftServer server, String route, String filter, int offset) {
        var catalog = catalog(server);
        String query = filter.strip().toLowerCase(Locale.ROOT);
        if (route.isEmpty()) {
            return catalog.stream().filter(line -> line.label().toLowerCase(Locale.ROOT).contains(query))
                    .sorted(Comparator.comparing(Line::label).thenComparing(Line::key)).skip(offset).limit(33)
                    .map(line -> new Choice(line.key(), line.label(), "")).toList();
        }
        for (var line : catalog) {
            if (line.key().equals(route)) {
                return choices(line.name(), line.color(), line.stops(), line.cyclic(), query, offset);
            }
        }
        return List.of();
    }

    static List<Choice> choices(String line, int color, List<Stop> stops, boolean cyclic, String query, int offset) {
        var result = new ArrayList<Choice>();
        for (int i = 0; i < stops.size() && result.size() < 33; i++) {
            Stop here = stops.get(i);
            if (!(here.name() + " " + here.number() + " " + here.kana() + " " + here.en()).toLowerCase(Locale.ROOT).contains(query)
                    || offset-- > 0) {
                continue;
            }
            var data = new JsonObject();
            data.addProperty("lineName", line);
            data.addProperty("color", String.format(Locale.ROOT, "#%06x", color & 0xffffff));
            write(data, "here", here);
            if (!here.kana().isEmpty()) {
                data.addProperty("kana", here.kana());
            }
            boolean wrap = cyclic && stops.size() > 1;
            Stop left = i > 0 ? stops.get(i - 1) : wrap ? stops.getLast() : null;
            Stop right = i + 1 < stops.size() ? stops.get(i + 1) : wrap ? stops.getFirst() : null;
            // At a turnback the return working heads straight back to the previous stop.
            if (left != null && left.equals(right)) {
                if (i == 0) {
                    left = null;
                } else {
                    right = null;
                }
            }
            if (left != null) {
                write(data, "left", left);
            }
            if (right != null) {
                write(data, "right", right);
            }
            String label = here.name() + " " + here.number() + "  (" + (left == null ? "—" : left.name())
                    + " → " + (right == null ? "—" : right.name()) + ")";
            result.add(new Choice(Integer.toString(i), clean(label, 160), data.toString()));
        }
        return result;
    }

    private static void write(JsonObject data, String key, Stop stop) {
        data.addProperty(key, stop.name());
        if (!stop.en().isEmpty()) {
            data.addProperty(key + "En", stop.en());
        }
        if (!stop.number().isEmpty()) {
            data.addProperty(key + "Number", stop.number());
        }
    }
}
