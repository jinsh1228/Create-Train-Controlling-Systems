package net.createtraincontrol.train.dispatch.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload.Status;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class DispatchPlanScreen extends Screen {
    /** {@code name} is the search text with platform and position; {@code label} is the name passengers see. */
    private record Option(String id, String name, String plan, String label) { }
    private record Link(String id, String route, String name) { }
    private enum Turn { NONE, TURNBACK, REVERSE }

    private record Stop(String station, Turn turn, boolean technical, Link outgoing) {
        boolean turnback() { return turn != Turn.NONE; }
    }
    private record Plan(String id, String name, String destination, String color, List<Stop> stops, List<Option> assigned, int assignedCount,
                        String parent, String variant, String priority, int ledColor) { }
    private record Section(String id, List<String> starts, List<String> ends, String mode, String via, java.util.Map<String, String> passing) { }
    private record Intermediate(String id, String name, boolean reversal, List<Option> alternatives) { }
    private enum Tab { STOPS, TRAINS, TRACKS, PLATFORMS }

    private static final List<String> MODES = List.of("SINGLE", "DOUBLE", "QUADRUPLE", "THROUGH", "REFUGE");
    private static final int ROWS = 4;
    private static final int STOP_LIST_X = 9, STOP_LIST_Y = 91, STOP_ROW_STEP = 17;
    /** Ticks without typing before a search is sent to the server for a cut-down list. */
    private static final int QUERY_DELAY = 8;
    private final BlockPos panel;
    private final ArrayList<Stop> stops = new ArrayList<>();
    private final ArrayList<Button> rows = new ArrayList<>();
    private List<Plan> plans = List.of();
    private List<Link> linked = List.of();
    private Button linkButton;
    private Button technicalButton;
    private Button turnbackButton;
    private List<Option> stations = List.of(), trains = List.of();
    private List<Section> sections = List.of();
    private java.util.Map<String, Option> known = java.util.Map.of();
    private boolean truncated;
    private String serverStations = "", serverTrains = "";
    private int queryDue = -1;
    private String routeId, route, pending = "", pendingTrack = "";
    private Status status;
    private String planId = "", service = "", destination = "", color = "4a9a73", parent = "", variant = "";
    private String stationFilter = "", trainFilter = "", trainId = "";
    private String platformFilter = "", priority = "0";
    /** The type's colour on three-colour LED boards: one of {@code DispatchPlans.LED_COLORS}, -1 to take it from {@link #color}. */
    private int ledColor = -1;
    private java.util.Map<String, Integer> platformRanks = java.util.Map.of();
    private int platformCandidate, platformRank;
    private String trackId = "", mode = "SINGLE", via = "", trackFilter = "";
    private final ArrayList<String> starts = new ArrayList<>(), ends = new ArrayList<>();
    private Button fromButton, toButton;
    private final java.util.Map<Button, String> tooltips = new java.util.WeakHashMap<>();
    private final java.util.Map<String, String> passing = new java.util.HashMap<>();
    private List<Intermediate> intermediate = List.of();
    private int previewDue = -1, intermediateIndex;
    private Boolean connected;
    private Button previousIntermediate, nextIntermediate, passingButton;
    private int position, candidate, assignedIndex, sectionIndex = -1, fromIndex, toIndex;
    private double stopScroll;
    private boolean waiting, initialized;
    private long revision;
    private Tab tab = Tab.STOPS;
    private int left, top, w;

    private DispatchPlanScreen(DispatchPlanPayload.View view) {
        super(label("title"));
        panel = view.panel();
        receive(view);
    }

    public static void accept(DispatchPlanPayload.View view) {
        var minecraft = Minecraft.getInstance();
        if (view.status() == Status.OPEN) {
            minecraft.setScreen(new DispatchPlanScreen(view));
        } else if (minecraft.screen instanceof DispatchPlanScreen screen && screen.panel.equals(view.panel())) {
            screen.receive(view);
        }
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("create_train_controlling_systems.dispatch.plan." + key, args);
    }

    private static List<Option> options(JsonArray array) {
        var result = new ArrayList<Option>();
        for (var value : array) {
            var option = value.getAsJsonObject();
            result.add(new Option(text(option, "id"), text(option, "name"), text(option, "plan"), text(option, "label")));
        }
        return List.copyOf(result);
    }

    private static String text(JsonObject value, String key) {
        return value.has(key) ? value.get(key).getAsString() : "";
    }

    private void receive(DispatchPlanPayload.View view) {
        boolean search = view.status() == Status.QUERY;
        if (!search && pending.equals("track_preview")) {
            waiting = false;
            pending = "";
            if (view.status() == Status.BUSY) {
                previewDue = QUERY_DELAY;
            } else if (view.status() == Status.TRACK_PREVIEW && previewDue < 0) {
                receivePreview(JsonParser.parseString(view.json()).getAsJsonObject());
            }
            return;
        }
        if (view.status() == Status.BUSY && !waiting) {
            queryDue = QUERY_DELAY; // A search sent too soon after another request is repeated.
            return;
        }
        if (!search) {
            waiting = false;
        }
        if (!search) {
            status = view.status() == Status.OPEN ? null : view.status();
        }
        var data = JsonParser.parseString(view.json()).getAsJsonObject();
        if (!data.has("routeId")) {
            return;
        }
        truncated = data.has("truncated") && data.get("truncated").getAsBoolean();
        serverStations = text(data, "stationQuery");
        serverTrains = text(data, "trainQuery");
        var names = new java.util.HashMap<String, Option>();
        if (data.has("known")) {
            for (var entry : data.getAsJsonObject("known").entrySet()) {
                var option = entry.getValue().getAsJsonObject();
                names.put(entry.getKey(), new Option(entry.getKey(), text(option, "name"), "", text(option, "label")));
            }
        }
        known = java.util.Map.copyOf(names);
        revision = data.get("revision").getAsLong();
        routeId = text(data, "routeId");
        route = text(data, "route");
        var routeChoices = new ArrayList<Link>();
        if (data.has("linked")) {
            for (var entry : data.getAsJsonArray("linked")) {
                var item = entry.getAsJsonObject();
                routeChoices.add(new Link(text(item, "id"), text(item, "route"), text(item, "name")));
            }
        }
        linked = List.copyOf(routeChoices);
        var old = plans;
        var definitions = new ArrayList<Plan>();
        for (var value : data.getAsJsonArray("plans")) {
            var json = value.getAsJsonObject();
            var turnbacks = new java.util.HashSet<Integer>();
            for (var entry : json.getAsJsonArray("turnbacks")) {
                turnbacks.add(entry.getAsInt());
            }
            var planStops = new ArrayList<Stop>();
            var technicalStops = new java.util.HashSet<Integer>();
            if (json.has("technicalStops")) {
                json.getAsJsonArray("technicalStops").forEach(entry -> technicalStops.add(entry.getAsInt()));
            }
            var reverses = new java.util.HashSet<Integer>();
            if (json.has("reverses")) {
                json.getAsJsonArray("reverses").forEach(entry -> reverses.add(entry.getAsInt()));
            }
            var outgoing = json.getAsJsonObject("outgoing");
            for (var stop : json.getAsJsonArray("stops")) {
                int index = planStops.size();
                var item = outgoing == null ? null : outgoing.getAsJsonObject(Integer.toString(index));
                var link = item == null ? null : linked.stream().filter(choice -> choice.id().equals(text(item, "id"))
                    && choice.route().equals(text(item, "route"))).findFirst()
                    .orElseGet(() -> new Link(text(item, "id"), text(item, "route"), ""));
                Turn turn = reverses.contains(index) ? Turn.REVERSE : turnbacks.contains(index) ? Turn.TURNBACK : Turn.NONE;
                planStops.add(new Stop(stop.getAsString(), turn, technicalStops.contains(index), link));
            }
            var assigned = options(json.getAsJsonArray("assigned"));
            definitions.add(new Plan(text(json, "id"), text(json, "name"), text(json, "destination"), text(json, "color"),
                List.copyOf(planStops), assigned, json.has("assignedCount") ? json.get("assignedCount").getAsInt() : assigned.size(), text(json, "parent"), text(json, "variant"), text(json, "priority"),
                json.has("ledColor") ? json.get("ledColor").getAsInt() : -1));
        }
        plans = List.copyOf(definitions);
        var ranks = new java.util.HashMap<String, Integer>();
        if (data.has("platforms")) {
            data.getAsJsonObject("platforms").entrySet().forEach(entry -> ranks.put(entry.getKey(), entry.getValue().getAsInt()));
        }
        platformRanks = java.util.Map.copyOf(ranks);
        stations = options(data.getAsJsonArray("stations"));
        if (tab == Tab.PLATFORMS) {
            useSavedPlatformRank();
        }
        trains = options(data.getAsJsonArray("trains"));
        var tracks = new ArrayList<Section>();
        for (var value : data.getAsJsonArray("tracks")) {
            var json = value.getAsJsonObject();
            var choices = new java.util.HashMap<String, String>();
            if (json.has("passing")) {
                json.getAsJsonObject("passing").entrySet().forEach(entry -> choices.put(entry.getKey(), entry.getValue().getAsString()));
            }
            tracks.add(new Section(text(json, "id"), endpointIds(json, "starts", "from"), endpointIds(json, "ends", "to"),
                text(json, "mode"), text(json, "via"), choices));
        }
        sections = List.copyOf(tracks);
        if (trainId.isEmpty()) {
            trainId = trains.stream().filter(train -> train.id().equals(text(data, "selected"))).map(Option::id).findFirst()
                .orElse(trains.isEmpty() ? "" : trains.getFirst().id());
        }
        if (search) {
            return; // Keep the fields being typed in; the lists are drawn from the new data.
        }
        if (view.status() == Status.OPEN) {
            var train = train();
            select(plans.stream().filter(item -> train != null && item.id().equals(train.plan())).findFirst()
                .orElse(plans.isEmpty() ? null : plans.getFirst()));
        } else if (status == Status.SAVED) {
            if (pending.equals("save")) {
                var plan = plan();
                if (plan == null) {
                    plan = plans.stream().filter(item -> old.stream().noneMatch(prior -> prior.id().equals(item.id()))).findFirst().orElse(null);
                }
                int previous = position;
                double previousScroll = stopScroll;
                select(plan);
                position = Math.clamp(previous, 0, Math.max(0, stops.size() - 1));
                stopScroll = Math.min(previousScroll, maxStopScroll());
            } else if (pending.equals("delete")) {
                select(plans.isEmpty() ? null : plans.getFirst());
            } else if (pending.startsWith("track_")) {
                selectTrack(sections.stream().filter(track -> track.id().equals(pendingTrack)).findFirst().orElse(null));
            }
        }
        if (initialized) {
            rebuildWidgets();
        }
    }

    private static List<String> endpointIds(JsonObject section, String key, String fallback) {
        if (!section.has(key)) {
            return List.of(text(section, fallback));
        }
        var ids = new ArrayList<String>();
        section.getAsJsonArray(key).forEach(value -> ids.add(value.getAsString()));
        return List.copyOf(ids);
    }

    private void receivePreview(JsonObject preview) {
        if (!preview.has("intermediate")) {
            return;
        }
        connected = preview.get("connected").getAsBoolean();
        var found = new ArrayList<Intermediate>();
        for (var item : preview.getAsJsonArray("intermediate")) {
            var station = item.getAsJsonObject();
            found.add(new Intermediate(text(station, "id"), text(station, "name"), station.get("reversal").getAsBoolean(),
                options(station.getAsJsonArray("alternatives"))));
        }
        intermediate = List.copyOf(found);
        intermediateIndex = Math.min(intermediateIndex, Math.max(0, intermediate.size() - 1));
        // Keep stale saved choices available for removal when the track or its signal blocks changed.
    }

    private Plan plan() {
        return plans.stream().filter(item -> item.id().equals(planId)).findFirst().orElse(null);
    }

    private void select(Plan plan) {
        planId = plan == null ? "" : plan.id();
        service = plan == null ? "" : plan.name();
        destination = plan == null ? "" : plan.destination();
        color = plan == null ? "4a9a73" : plan.color();
        ledColor = plan == null ? -1 : plan.ledColor();
        parent = plan == null ? "" : plan.parent();
        variant = plan == null ? "" : plan.variant();
        priority = plan == null || plan.priority().isBlank() ? "0" : plan.priority();
        stops.clear();
        if (plan != null) {
            stops.addAll(plan.stops());
        }
        position = assignedIndex = 0;
        stopScroll = 0;
        if (initialized) {
            rebuildWidgets();
        }
    }

    private void newVariant() {
        var source = plan();
        if (source == null) {
            return;
        }
        tab = Tab.STOPS;
        planId = "";
        parent = source.parent().isEmpty() ? source.id() : source.parent();
        service = source.name();
        color = source.color();
        ledColor = source.ledColor();
        variant = "";
        destination = "";
        stops.clear();
        stops.addAll(source.stops());
        assignedIndex = 0;
        position = Math.clamp(position, 0, stops.size() - 1);
        revealSelectedStop();
        rebuildWidgets();
    }

    private void cyclePlan(int change) {
        if (!waiting && !plans.isEmpty()) {
            var current = plan();
            int index = current == null ? -1 : plans.indexOf(current);
            select(plans.get(index < 0 && change < 0 ? plans.size() - 1 : Math.floorMod(index + change, plans.size())));
        }
    }

    private void selectTrack(Section section) {
        sectionIndex = section == null ? -1 : sections.indexOf(section);
        trackId = section == null ? "" : section.id();
        starts.clear();
        ends.clear();
        if (section != null) {
            starts.addAll(section.starts());
            ends.addAll(section.ends());
        }
        mode = section == null ? "SINGLE" : section.mode();
        via = section == null ? "" : section.via();
        fromIndex = toIndex = 0;
        passing.clear();
        if (section != null) {
            passing.putAll(section.passing());
        }
        refreshPreview();
        if (initialized) {
            rebuildWidgets();
        }
    }

    private static List<Option> filtered(List<Option> options, String query) {
        String key = query.strip().toLowerCase(Locale.ROOT);
        return key.isEmpty() ? options : options.stream().filter(option -> option.name().toLowerCase(Locale.ROOT).contains(key)).toList();
    }

    private static Option option(List<Option> options, int i) {
        return options.isEmpty() ? null : options.get(Math.floorMod(i, options.size()));
    }

    private Option train() {
        return trains.stream().filter(option -> option.id().equals(trainId)).findFirst().orElse(null);
    }

    private void cycleTrain(int change) {
        var list = filtered(trains, trainFilter);
        var current = train();
        int i = current == null ? -1 : list.indexOf(current);
        var next = option(list, i < 0 && change < 0 ? -1 : i + change);
        if (next != null) {
            trainId = next.id();
        }
    }

    private List<Option> stopOptions() {
        return filtered(stations, stationFilter).stream().filter(option -> platformRanks.getOrDefault(option.id(), 0) != DispatchPlanPayload.PASS_ONLY).toList();
    }

    private void addStop() {
        var station = option(stopOptions(), candidate);
        if (station == null || stops.size() >= 48) {
            return;
        }
        int insert = stops.isEmpty() ? 0 : position + 1;
        var previous = stops.isEmpty() ? null : stops.get(position).outgoing();
        stops.add(insert, new Stop(station.id(), Turn.NONE, false, previous));
        position = insert;
        revealSelectedStop();
    }

    private void replaceStop() {
        var station = option(stopOptions(), candidate);
        if (station != null && !stops.isEmpty()) {
            var selected = stops.get(position);
            stops.set(position, new Stop(station.id(), selected.turn(), selected.technical(), selected.outgoing()));
            revealSelectedStop();
        }
    }

    private void moveStop(int offset) {
        int next = position + offset;
        if (next >= 0 && next < stops.size()) {
            java.util.Collections.swap(stops, position, next);
            position = next;
            revealSelectedStop();
        }
    }

    private void removeStop() {
        if (!stops.isEmpty()) {
            stops.remove(position);
            position = Math.min(position, Math.max(0, stops.size() - 1));
            revealSelectedStop();
        }
    }

    private void markTurnback() {
        if (!stops.isEmpty()) {
            var stop = stops.get(position);
            Turn next = switch (stop.turn()) {
                case NONE -> Turn.TURNBACK;
                case TURNBACK -> Turn.REVERSE;
                case REVERSE -> Turn.NONE;
            };
            stops.set(position, new Stop(stop.station(), next, stop.technical(), stop.outgoing()));
            revealSelectedStop();
        }
    }

    private void toggleTechnicalStop() {
        if (!stops.isEmpty()) {
            var stop = stops.get(position);
            stops.set(position, new Stop(stop.station(), stop.turn(), !stop.technical(), stop.outgoing()));
            revealSelectedStop();
        }
    }

    private void cycleLink() {
        if (stops.isEmpty()) {
            return;
        }
        var stop = stops.get(position);
        int index = stop.outgoing() == null ? -1 : linked.indexOf(stop.outgoing());
        Link next = index + 1 < linked.size() ? linked.get(index + 1) : null;
        if (stop.outgoing() != null && index < 0) {
            next = null;
        }
        stops.set(position, new Stop(stop.station(), stop.turn(), stop.technical(), next));
        revealSelectedStop();
    }

    private void send(String action, String train) {
        if (waiting || routeId == null) {
            return;
        }
        var input = new JsonObject();
        input.addProperty("routeId", routeId);
        input.addProperty("stationQuery", stationQuery());
        input.addProperty("trainQuery", trainFilter);
        if (action.equals("platform_rank")) {
            var platform = option(filtered(stations, platformFilter), platformCandidate);
            if (platform == null) {
                return;
            }
            input.addProperty("station", platform.id());
            input.addProperty("rank", platformRank);
        } else if (action.startsWith("track_")) {
            if (action.equals("track_delete") && trackId.isEmpty()) {
                return;
            }
            if (!action.equals("track_delete") && !hasEndpoints()) {
                status = Status.TRACK_ENDPOINTS;
                return;
            }
            var track = new JsonObject();
            pendingTrack = trackId.isEmpty() ? UUID.randomUUID().toString() : trackId;
            track.addProperty("id", pendingTrack);
            if (!action.equals("track_delete")) {
                track.add("starts", endpointJson(starts));
                track.add("ends", endpointJson(ends));
            }
            track.addProperty("mode", mode);
            track.addProperty("via", via);
            track.addProperty("discover", true);
            var choices = new JsonObject();
            passing.forEach(choices::addProperty);
            track.add("passing", choices);
            input.add("track", track);
        } else {
            if (!action.equals("save") && planId.isEmpty() || (action.equals("assign") || action.equals("unassign")) && train.isEmpty()) {
                return;
            }
            if (action.equals("save") && ((parent.isEmpty() ? service.isBlank() : variant.isBlank()) || stops.size() < 2)) {
                status = stops.size() < 2 ? Status.STOPS : Status.INVALID;
                return;
            }
            if (!planId.isEmpty()) {
                input.addProperty("id", planId);
            }
            if (!parent.isEmpty()) {
                input.addProperty("parent", parent);
                input.addProperty("variant", variant);
            }
            input.addProperty("service", service);
            input.addProperty("priority", priority.isBlank() ? "0" : priority);
            input.addProperty("destination", destination);
            input.addProperty("color", color);
            input.addProperty("ledColor", ledColor);
            input.addProperty("train", train);
            var selected = new JsonArray();
            var turnbacks = new JsonArray();
            var reverses = new JsonArray();
            var technicalStops = new JsonArray();
            var outgoing = new JsonObject();
            for (var stop : stops) {
                if (stop.turnback()) {
                    turnbacks.add(selected.size());
                }
                if (stop.turn() == Turn.REVERSE) {
                    reverses.add(selected.size());
                }
                if (stop.technical()) {
                    technicalStops.add(selected.size());
                }
                if (stop.outgoing() != null) {
                    var link = new JsonObject();
                    link.addProperty("id", stop.outgoing().id());
                    link.addProperty("route", stop.outgoing().route());
                    outgoing.add(Integer.toString(selected.size()), link);
                }
                selected.add(stop.station());
            }
            input.add("stops", selected);
            input.add("turnbacks", turnbacks);
            input.add("reverses", reverses);
            input.add("technicalStops", technicalStops);
            input.add("outgoing", outgoing);
        }
        pending = action;
        waiting = true;
        PacketDistributor.sendToServer(new DispatchPlanPayload.Edit(panel, revision, action, input.toString()));
    }

    private static JsonArray endpointJson(List<String> ids) {
        var array = new JsonArray();
        ids.forEach(array::add);
        return array;
    }

    private String stationQuery() {
        return tab == Tab.TRACKS ? trackFilter : tab == Tab.PLATFORMS ? platformFilter : stationFilter;
    }

    /** A long network sends only part of its lists; typing then searches on the server. */
    private void searchLater() {
        if (truncated || !serverStations.isEmpty() || !serverTrains.isEmpty()) {
            queryDue = QUERY_DELAY;
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (previewDue >= 0 && tab == Tab.TRACKS && !waiting && --previewDue <= 0) {
            previewDue = -1;
            send("track_preview", "");
            return;
        }
        if (queryDue < 0 || --queryDue > 0) {
            return;
        }
        if (waiting || routeId == null) {
            queryDue = QUERY_DELAY;
            return;
        }
        queryDue = -1;
        if (stationQuery().strip().toLowerCase(Locale.ROOT).equals(serverStations)
                && trainFilter.strip().toLowerCase(Locale.ROOT).equals(serverTrains)) {
            return;
        }
        var input = new JsonObject();
        input.addProperty("routeId", routeId);
        input.addProperty("stationQuery", stationQuery());
        input.addProperty("trainQuery", trainFilter);
        PacketDistributor.sendToServer(new DispatchPlanPayload.Edit(panel, revision, "query", input.toString()));
    }

    @Override
    protected void init() {
        initialized = false;
        w = Math.min(420, width - 12);
        left = (width - w) / 2;
        top = Math.max(2, (height - 223) / 2);
        rows.clear();
        int tabWidth = Math.min(77, (w - 27) / 4);
        button("tab_stops", 9, 22, tabWidth, () -> tab(Tab.STOPS)).active = tab != Tab.STOPS;
        button("tab_trains", 12 + tabWidth, 22, tabWidth, () -> tab(Tab.TRAINS)).active = tab != Tab.TRAINS;
        button("tab_tracks", 15 + 2 * tabWidth, 22, tabWidth, () -> tab(Tab.TRACKS)).active = tab != Tab.TRACKS;
        button("tab_platforms", 18 + 3 * tabWidth, 22, tabWidth, () -> tab(Tab.PLATFORMS)).active = tab != Tab.PLATFORMS;
        button("close", w - 52, 200, 43, this::onClose);
        if (tab == Tab.STOPS || tab == Tab.TRAINS) {
            button("<", 9, 43, 18, () -> cyclePlan(-1));
            button(">", w - 177, 43, 18, () -> cyclePlan(1));
            button("new", w - 156, 43, 38, () -> { tab = Tab.STOPS; select(null); });
            var add = button("new_short", w - 115, 43, 63, this::newVariant);
            add.active = plan() != null;
            add.setTooltip(Tooltip.create(label("new_short_tip")));
            button("delete", w - 49, 43, 40, () -> send("delete", ""));
        }
        switch (tab) {
            case STOPS -> initStops();
            case TRAINS -> initTrains();
            case TRACKS -> initTracks();
            case PLATFORMS -> initPlatforms();
        }
        initialized = true;
    }

    private void tab(Tab target) {
        if (tab != target) {
            tab = target;
            rebuildWidgets();
        }
    }

    private void initStops() {
        int half = (w - 188) / 2;
        if (parent.isEmpty()) {
            // the colour on three-colour LED boards: automatic (from the colour beside it), red, orange or green
            var led = button("", w - 170, 64, 56, () -> {
                var colors = net.createtraincontrol.train.dispatch.DispatchPlans.LED_COLORS;
                ledColor = ledColor == -1 ? colors.getFirst() : colors.indexOf(ledColor) + 1 < colors.size() ? colors.get(colors.indexOf(ledColor) + 1) : -1;
                rebuildWidgets();
            });
            led.setMessage(ledColor == -1 ? label("led_color.auto")
                : label("led_color").copy().append(Component.literal(" ■").withColor(ledColor)));
            led.setTooltip(Tooltip.create(label("led_color_tip")));
            field(9, 64, half, 48, "service", service, value -> service = value);
            // Used only by a service without turnbacks (a loop); otherwise the next turnback is the destination.
            field(13 + half, 64, half, 48, "destination", destination, value -> destination = value);
            field(w - 110, 64, 54, 6, "color", color, value -> color = value).setTooltip(Tooltip.create(label("color_tip")));
            var order = field(w - 52, 64, 43, 2, "service_rank", priority, value -> priority = value);
            order.setFilter(value -> value.matches("[0-9]{0,2}"));
            order.setTooltip(Tooltip.create(label("service_rank_tip")));
        } else {
            field(9, 64, half, 48, "short_name", variant, value -> variant = value);
        }
        field(9, 163, w - 18, 80, "station_filter", stationFilter, value -> {
            stationFilter = value;
            candidate = 0;
            searchLater();
        });
        for (int i = 0; i < ROWS; i++) {
            int visible = i;
            rows.add(button("", STOP_LIST_X, STOP_LIST_Y + i * STOP_ROW_STEP, stopListWidth(), () -> {
                int index = firstVisibleStop() + visible;
                if (index < stops.size()) {
                    position = index;
                }
            }));
        }
        button("↑", w - 77, 91, 32, () -> moveStop(-1));
        button("↓", w - 41, 91, 32, () -> moveStop(1));
        button("remove", w - 77, 108, 68, this::removeStop);
        turnbackButton = button("turnback", w - 117, 125, 50, this::markTurnback);
        turnbackButton.setTooltip(Tooltip.create(label("turnback_tip")));
        technicalButton = button("passenger_handling", w - 65, 125, 56, this::toggleTechnicalStop);
        linkButton = button("through_link", w - 77, 142, 68, this::cycleLink);
        button("<", 9, 180, 18, () -> candidate--);
        button(">", w - 140, 180, 18, () -> candidate++);
        button("replace_platform", w - 119, 180, 56, this::replaceStop).setTooltip(Tooltip.create(label("replace_platform_tip")));
        button("add", w - 60, 180, 51, this::addStop);
        button("save", w - 101, 200, 46, () -> send("save", ""));
    }

    private List<Option> assigned() {
        var plan = plan();
        return plan == null ? List.of() : plan.assigned().stream().sorted(java.util.Comparator.comparing(Option::name).thenComparing(Option::id)).toList();
    }

    private void initTrains() {
        for (int i = 0; i < ROWS; i++) {
            int visible = i;
            rows.add(button("", 9, 82 + i * 17, w - 98, () -> {
                var list = assigned();
                int index = rowStart(assignedIndex, list.size()) + visible;
                if (index < list.size()) {
                    assignedIndex = index;
                }
            }));
        }
        button("<", w - 84, 82, 33, () -> assignedIndex = Math.max(0, assignedIndex - 1));
        button(">", w - 48, 82, 39, () -> assignedIndex = Math.min(Math.max(0, assigned().size() - 1), assignedIndex + 1));
        button("unassign", w - 84, 102, 75, () -> {
            var selected = option(assigned(), assignedIndex);
            if (selected != null) {
                send("unassign", selected.id());
            }
        });
        field(9, 157, w - 18, 80, "train_filter", trainFilter, value -> {
            trainFilter = value;
            searchLater();
            var list = filtered(trains, value);
            var current = train();
            if (current == null || !list.contains(current)) {
                trainId = list.isEmpty() ? "" : list.getFirst().id();
            }
        });
        button("<", 9, 176, 18, () -> cycleTrain(-1));
        button(">", w - 81, 176, 18, () -> cycleTrain(1));
        button("assign", w - 60, 176, 51, () -> send("assign", trainId));
    }

    private void initPlatforms() {
        field(9, 78, w - 18, 80, "station_filter", platformFilter, value -> {
            platformFilter = value;
            platformCandidate = 0;
            useSavedPlatformRank();
            searchLater();
        });
        button("<", 9, 102, 18, () -> cyclePlatform(-1));
        button(">", w - 27, 102, 18, () -> cyclePlatform(1));
        button("<", 9, 139, 18, () -> platformRank = Math.floorMod(platformRank - 1, DispatchPlanPayload.PASS_ONLY + 1));
        button(">", w - 27, 139, 18, () -> platformRank = (platformRank + 1) % (DispatchPlanPayload.PASS_ONLY + 1));
        button("save", w - 101, 200, 46, () -> send("platform_rank", ""));
    }

    private void cyclePlatform(int step) {
        platformCandidate += step;
        useSavedPlatformRank();
    }

    private void useSavedPlatformRank() {
        var platform = option(filtered(stations, platformFilter), platformCandidate);
        platformRank = platform == null ? 0 : platformRanks.getOrDefault(platform.id(), 0);
    }

    private void initTracks() {
        button("<", 9, 43, 18, () -> cycleTrack(-1));
        button(">", w - 111, 43, 18, () -> cycleTrack(1));
        button("new", w - 90, 43, 38, () -> selectTrack(null));
        button("delete", w - 49, 43, 40, () -> send("track_delete", ""));
        field(9, 85, w - 18, 80, "station_filter", trackFilter, value -> {
            trackFilter = value;
            fromIndex = toIndex = 0;
            searchLater();
        });
        button("<", 9, 105, 18, () -> fromIndex--);
        button(">", w - 94, 105, 18, () -> fromIndex++);
        fromButton = button("from", w - 73, 105, 64, () -> selectEndpoint(true));
        button("<", 9, 125, 18, () -> toIndex--);
        button(">", w - 94, 125, 18, () -> toIndex++);
        toButton = button("to", w - 73, 125, 64, () -> selectEndpoint(false));
        button("<", 9, 145, 18, () -> cycleMode(-1));
        button(">", 159, 145, 18, () -> cycleMode(1));
        var extend = button("track_extend", w - 109, 145, 100, this::extendTrack);
        extend.active = !trackId.isEmpty();
        extend.setTooltip(Tooltip.create(label("track_extend_help")));
        previousIntermediate = button("<", 9, 164, 18, () -> intermediateIndex--);
        nextIntermediate = button(">", w - 121, 164, 18, () -> intermediateIndex++);
        passingButton = button("passing_set", w - 99, 164, 90, this::cyclePassing);
        field(9, 181, w - 18, 37, "waypoint", via, value -> {
            via = value;
            passing.clear();
            refreshPreview();
        });
        button("save", w - 101, 200, 46, () -> send("track_save", ""));
    }

    private void cycleTrack(int delta) {
        if (!sections.isEmpty()) {
            int next = sectionIndex < 0 && delta < 0 ? sections.size() - 1 : Math.floorMod(sectionIndex + delta, sections.size());
            selectTrack(sections.get(next));
        }
    }

    private void extendTrack() {
        var section = sections.stream().filter(item -> item.id().equals(trackId)).findFirst().orElse(null);
        if (section != null) {
            status = null;
            trackFilter = "";
            selectTrack(null);
            starts.addAll(section.ends());
            mode = section.mode();
            searchLater();
        }
    }

    private void cycleMode(int delta) {
        mode = MODES.get(Math.floorMod(MODES.indexOf(mode) + delta, MODES.size()));
        passing.clear();
        refreshPreview();
    }

    private void selectEndpoint(boolean start) {
        var selected = start ? starts : ends;
        var picked = option(endpointOptions(selected), start ? fromIndex : toIndex);
        if (picked == null) {
            return;
        }
        if (!selected.remove(picked.id())) {
            if (!canAdd(selected, start ? ends : starts, picked.id())) {
                return;
            }
            selected.add(picked.id());
        }
        passing.clear();
        status = null;
        refreshPreview();
    }

    private List<Option> endpointOptions(List<String> selected) {
        var candidates = new java.util.LinkedHashMap<String, Option>();
        filtered(stations, trackFilter).forEach(station -> candidates.put(station.id(), station));
        selected.forEach(id -> candidates.putIfAbsent(id, savedEndpoint(id)));
        return List.copyOf(candidates.values());
    }

    private static boolean canAdd(List<String> chosen, List<String> other, String id) {
        return !other.contains(id) && chosen.size() < DispatchPlanPayload.MAX_TRACK_PLATFORMS
            && (chosen.size() + 1) * Math.max(1, other.size()) <= DispatchPlanPayload.MAX_TRACK_PAIRS;
    }

    private boolean hasEndpoints() {
        return !starts.isEmpty() && !ends.isEmpty();
    }

    private void refreshPreview() {
        intermediate = List.of();
        intermediateIndex = 0;
        connected = null;
        previewDue = hasEndpoints() ? QUERY_DELAY : -1;
    }

    private void cyclePassing() {
        var selected = optionIntermediate();
        if (selected == null) {
            passing.clear();
            return;
        }
        var alternatives = selected.alternatives();
        String current = passing.get(selected.id());
        if (current == null && !alternatives.isEmpty()) {
            passing.put(selected.id(), alternatives.getFirst().id());
            return;
        }
        for (int i = 0; i + 1 < alternatives.size(); i++) {
            if (alternatives.get(i).id().equals(current)) {
                passing.put(selected.id(), alternatives.get(i + 1).id());
                return;
            }
        }
        passing.remove(selected.id());
    }

    private Intermediate optionIntermediate() {
        return intermediate.isEmpty() ? null : intermediate.get(Math.floorMod(intermediateIndex, intermediate.size()));
    }

    private EditBox field(int x, int y, int fieldWidth, int max, String key, String initial, java.util.function.Consumer<String> action) {
        var field = new EditBox(font, left + x, top + y, fieldWidth, 15, label(key));
        field.setMaxLength(max);
        field.setValue(initial);
        field.setHint(label(key));
        field.setResponder(action);
        return addRenderableWidget(field);
    }

    private Button button(String key, int x, int y, int buttonWidth, Runnable action) {
        var caption = key.length() <= 1 ? Component.literal(key) : label(key);
        return addRenderableWidget(Button.builder(caption, unused -> { if (!waiting) action.run(); })
            .bounds(left + x, top + y, buttonWidth, 16).build());
    }

    private Option stationOption(String id) {
        var option = known.get(id);
        return option != null ? option : stations.stream().filter(item -> item.id().equals(id)).findFirst().orElse(null);
    }

    private Option savedEndpoint(String id) {
        var option = stationOption(id);
        return option != null ? option : new Option(id, id, "", "");
    }

    private String endpointName(List<String> ids) {
        if (ids.isEmpty()) {
            return "—";
        }
        return ids.size() == 1 ? savedEndpoint(ids.getFirst()).name() : label("endpoints_count", stationLabel(ids.getFirst()), ids.size()).getString();
    }

    private String station(String id) {
        var option = stationOption(id);
        return option == null ? id : option.name();
    }

    /** The name shown on train displays, without the platform and position used to pick it. */
    private String stationLabel(String id) {
        var option = stationOption(id);
        return option == null ? id : option.label().isEmpty() ? option.name() : option.label();
    }

    private static int rowStart(int selection, int size) {
        return Math.clamp(selection - ROWS + 1, 0, Math.max(0, size - ROWS));
    }

    private int stopListWidth() {
        return w - 128;
    }

    private int firstVisibleStop() {
        return (int) Math.round(stopScroll);
    }

    private int maxStopScroll() {
        return Math.max(0, stops.size() - ROWS);
    }

    private void revealSelectedStop() {
        stopScroll = Math.clamp(firstVisibleStop(), Math.max(0, position - ROWS + 1), Math.min(position, maxStopScroll()));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (tab == Tab.STOPS && scrollY != 0 && stops.size() > ROWS
                && mouseX >= left + STOP_LIST_X && mouseX < left + STOP_LIST_X + stopListWidth()
                && mouseY >= top + STOP_LIST_Y && mouseY < top + STOP_LIST_Y + ROWS * STOP_ROW_STEP) {
            stopScroll = Math.clamp(stopScroll - scrollY, 0, maxStopScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** Matches the server: the next turnback, or for a loop the fixed destination, else the next stop. */
    private String nextTerminus() {
        if (stops.isEmpty()) {
            return "";
        }
        String nextPassenger = "";
        String lastPassenger = "";
        for (int offset = 1; offset <= stops.size(); offset++) {
            var stop = stops.get((position + offset) % stops.size());
            if (!stop.technical()) {
                lastPassenger = stationLabel(stop.station());
                if (nextPassenger.isEmpty()) {
                    nextPassenger = lastPassenger;
                }
            }
            if (stop.turnback() && !lastPassenger.isEmpty()) {
                return lastPassenger;
            }
        }
        return destination.isBlank() ? nextPassenger : destination.strip();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.renderBackground(graphics, mouseX, mouseY, delta);
        graphics.fill(left, top, left + w, top + 223, 0xff303940);
        graphics.renderOutline(left, top, w, 223, 0xff8297a1);
        line(graphics, route == null || route.isEmpty() ? title : title.copy().append("  ").append(route), 9, 8, w - 18);
        if (tab == Tab.STOPS || tab == Tab.TRAINS) {
            var selected = parent.isEmpty() ? planId.isEmpty() ? label("draft") : Component.literal(service)
                : label(variant.isBlank() ? "short_draft" : "short_title", service, variant);
            line(graphics, selected, 32, 47, w - 212);
        }
        switch (tab) {
            case STOPS -> {
                if (!parent.isEmpty()) {
                    line(graphics, label("short_inherits", service), 13 + (w - 84) / 2, 68, (w + 48) / 2);
                }
                line(graphics, label("stop_count", stops.size()), 9, 81, 94);
                String terminus = nextTerminus();
                if (!terminus.isEmpty()) {
                    line(graphics, label("terminus", terminus), 104, 81, w - (parent.isEmpty() ? 173 : 114));
                }
                if (parent.isEmpty()) {
                    line(graphics, label("service_rank"), w - 52, 81, 43);
                    // the LCD colour as typed, under its field
                    if (color.matches("[0-9a-fA-F]{6}")) {
                        graphics.fill(left + w - 110, top + 80, left + w - 56, top + 82, 0xff000000 | Integer.parseInt(color, 16));
                    }
                }
                int start = firstVisibleStop();
                var selected = stops.isEmpty() ? null : stops.get(position).outgoing();
                var turn = stops.isEmpty() ? Turn.NONE : stops.get(position).turn();
                turnbackButton.active = !stops.isEmpty();
                turnbackButton.setMessage(label(switch (turn) {
                    case NONE -> "turnback";
                    case TURNBACK -> "turnback_selected";
                    case REVERSE -> "reverse_mark";
                }));
                technicalButton.active = !stops.isEmpty();
                technicalButton.setMessage(label(!stops.isEmpty() && stops.get(position).technical()
                    ? "technical_mark" : "passenger_handling"));
                technicalButton.setTooltip(Tooltip.create(label("technical_tip")));
                linkButton.active = !stops.isEmpty() && (!linked.isEmpty() || selected != null);
                linkButton.setMessage(label("through_link"));
                linkButton.setTooltip(Tooltip.create(label("through_tip", selected == null ? route
                    : selected.name().isEmpty() ? label("through_missing").getString() : selected.name())));
                for (int row = 0; row < ROWS; row++) {
                    int i = start + row;
                    String name = i >= stops.size() ? "" : (i == position ? "> " : "") + (i + 1) + ". " + station(stops.get(i).station());
                    if (i < stops.size()) {
                        var stop = stops.get(i);
                        if (stop.turn() == Turn.REVERSE) {
                            name += "  · " + label(stop.technical() ? "siding_mark" : "reverse_mark").getString();
                        } else {
                            if (stop.turnback()) {
                                name += "  · " + label("turnback_mark").getString();
                            }
                            if (stop.technical()) {
                                name += "  · " + label("technical_mark").getString();
                            }
                        }
                    }
                    if (i < stops.size() && stops.get(i).outgoing() != null) {
                        String line = stops.get(i).outgoing().name();
                        name = name + " → " + (line.isEmpty() ? label("through_missing").getString() : line);
                    }
                    renderRow(rows.get(row), name);
                }
                var candidate = option(stopOptions(), this.candidate);
                line(graphics, candidate == null ? label("no_match") : Component.literal(candidate.name()), 32, 184, w - 174);
            }
            case TRAINS -> {
                var list = assigned();
                assignedIndex = Math.clamp(assignedIndex, 0, Math.max(0, list.size() - 1));
                var current = plan();
                line(graphics, label("assigned_count", current == null ? list.size() : current.assignedCount()), 9, 67, w - 18);
                int start = rowStart(assignedIndex, list.size());
                for (int row = 0; row < ROWS; row++) {
                    int i = start + row;
                    renderRow(rows.get(row), i >= list.size() ? "" : (i == assignedIndex ? "> " : "") + list.get(i).name());
                }
                var train = train();
                var assignedPlan = train == null ? null : plans.stream().filter(plan -> plan.id().equals(train.plan())).findFirst().orElse(null);
                line(graphics, train == null ? label("no_match") : Component.literal(train.name()
                    + (assignedPlan == null ? "" : "  /  " + assignedPlan.name() + (assignedPlan.variant().isEmpty() ? "" : " · " + assignedPlan.variant()))), 32, 180, w - 117);
            }
            case PLATFORMS -> {
                line(graphics, label("platforms_count", platformRanks.size()), 9, 52, w - 18);
                line(graphics, label("platforms_note"), 9, 66, w - 18);
                var platform = option(filtered(stations, platformFilter), platformCandidate);
                if (platform != null) {
                    int saved = platformRanks.getOrDefault(platform.id(), 0);
                    line(graphics, label("platform_current", label("rank_" + saved)), 9, 123, w - 18);
                    line(graphics, Component.literal(platform.name()), 32, 106, w - 64);
                }
                line(graphics, label("platform_apply", label("rank_" + platformRank)), 32, 143, w - 64);
                line(graphics, label("platform_help"), 9, 165, w - 18);
            }
            case TRACKS -> {
                line(graphics, trackId.isEmpty() ? label("track_draft", sections.size()) : label("track_index", sectionIndex + 1, sections.size()),
                    32, 47, w - 148);
                line(graphics, label("section_endpoints", endpointName(starts), endpointName(ends)), 9, 68, w - 18);
                drawEndpoint(graphics, starts, ends, fromIndex, fromButton, "from", 109);
                drawEndpoint(graphics, ends, starts, toIndex, toButton, "to", 129);
                line(graphics, label("mode_" + mode.toLowerCase(Locale.ROOT)), 32, 149, 123);
                drawIntermediate(graphics);
            }
        }
        if (waiting || status != null) {
            line(graphics, label(waiting ? pending.equals("track_preview") ? "track_scanning" : "waiting" : status.translationSuffix()),
                9, 204, w - 111);
        } else if (truncated) {
            line(graphics, label("truncated"), 9, 204, w - 111);
        }
    }

    private void drawEndpoint(GuiGraphics graphics, List<String> chosen, List<String> other, int index, Button button, String side, int y) {
        var option = option(endpointOptions(chosen), index);
        boolean selected = option != null && chosen.contains(option.id());
        button.setMessage(label(selected ? side + "_remove" : side));
        button.active = option != null && (selected || canAdd(chosen, other, option.id()));
        String summary = String.join("\n", chosen.stream().map(this::station).toList());
        if (!summary.equals(tooltips.put(button, summary))) {
            button.setTooltip(summary.isEmpty() ? null : Tooltip.create(Component.literal(summary)));
        }
        line(graphics, option == null ? label("no_match") : Component.literal((selected ? "✓ " : "") + option.name()), 32, y, w - 129);
    }

    private void drawIntermediate(GuiGraphics graphics) {
        var selected = optionIntermediate();
        previousIntermediate.active = nextIntermediate.active = intermediate.size() > 1;
        if (selected == null) {
            passingButton.active = !passing.isEmpty();
            passingButton.setMessage(label("passing_clear"));
            passingButton.setTooltip(null);
            if (connected != null) {
                line(graphics, label(connected ? "track_no_intermediate" : "track_unreachable"), 32, 168, w - 159);
            }
            return;
        }
        String choice = passing.get(selected.id());
        var alternate = selected.alternatives().stream().filter(option -> option.id().equals(choice)).findFirst().orElse(null);
        passingButton.active = choice != null || !selected.alternatives().isEmpty();
        passingButton.setMessage(label(choice == null ? "passing_set" : "passing_enabled"));
        passingButton.setTooltip(alternate == null ? null : Tooltip.create(Component.literal(alternate.name())));
        String name = selected.reversal() ? "↔ " + selected.name() : selected.name();
        line(graphics, label("track_intermediate", Math.floorMod(intermediateIndex, intermediate.size()) + 1, intermediate.size(), name),
            32, 168, w - 159);
    }

    private void renderRow(Button button, String text) {
        button.visible = !text.isEmpty();
        button.setMessage(Component.literal(font.plainSubstrByWidth(text, button.getWidth() - 8)));
    }

    private void line(GuiGraphics graphics, Component content, int x, int y, int available) {
        graphics.drawString(font, font.plainSubstrByWidth(content.getString(), available), left + x, top + y, 0xfff1f5f6);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
