package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import java.util.UUID;

import net.createfrontier.computer.ControlComputerEntity;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload.Status;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

/**
 * One dispatch session per route. The computer extension owns the original session and
 * any additional ones. Monitors and control panels share selections only on the same route.
 */
public final class DispatchConsole {
    private static final Object KEY = DispatchConsole.class;
    private final ControlComputerEntity computer;
    private UUID confirmPlayer;
    private UUID selectedTrain;
    private int selectedStation = -1, patternIndex, page;
    private String destinationChoice = "";
    private String shownPattern = "";
    private long confirmUntil;
    private DispatchData.Line line;
    // Shared by windows showing the same route, isolated from every other route.
    private final Map<UUID, DispatchConsole> additional = new HashMap<>();

    DispatchConsole display(BlockPos board, DispatchLayout.View view) {
        if (line == null) {
            return this;
        }
        UUID route = line.selections.get(new DispatchData.Display(board, view));
        return route == null ? this : additional.getOrDefault(route, this);
    }

    private DispatchConsole attach(DispatchData.Line saved) {
        var child = new DispatchConsole(computer);
        child.line = saved;
        additional.put(saved.route, child);
        return child;
    }

    private void select(DispatchData data, BlockPos board, DispatchLayout.View view, UUID route) {
        if (line.route == null) {
            line.route = route;
            data.adoptTargets(line);
        } else if (!route.equals(line.route) && !additional.containsKey(route)) {
            var saved = new DispatchData.Line(UUID.randomUUID(), line.owner, line.dimension, line.pos);
            saved.rack = line.computer;
            saved.route = route;
            saved.powered = line.powered;
            data.adoptTargets(saved);
            data.lines.put(saved.computer, saved);
            attach(saved);
        }
        var key = new DispatchData.Display(board.immutable(), view);
        if (route.equals(line.route)) {
            line.selections.remove(key);
        } else {
            line.selections.put(key, route);
        }
        data.setDirty();
        DispatchTracks.invalidate();
    }

    private void each(java.util.function.Consumer<DispatchConsole> action) {
        action.accept(this);
        additional.values().forEach(action);
    }

    private DispatchConsole(ControlComputerEntity computer) {
        this.computer = computer;
    }

    public static DispatchConsole of(ControlComputerEntity computer) {
        return computer.extension(KEY, DispatchConsole::new);
    }

    /** Keeps the line of every computer with an owner in {@link DispatchData}. */
    public static final ControlComputerEntity.Extension EXTENSION = new ControlComputerEntity.Extension() {
        @Override
        public void tick(ControlComputerEntity computer) {
            if (computer.owner() != null) {
                of(computer).tick();
            }
        }

        @Override
        public void powerLost(ControlComputerEntity computer) {
            of(computer).each(DispatchConsole::powerLost);
        }

        @Override
        public void stopped(ControlComputerEntity computer, net.createfrontier.api.computer.ComputerPower.Stop reason) {
            of(computer).each(DispatchConsole::holdAll);
        }

        @Override
        public void removed(ControlComputerEntity computer, boolean moved) {
            of(computer).removed();
        }

        @Override
        public void unloaded(ControlComputerEntity computer) {
            of(computer).each(console -> {
                if (console.line != null) {
                    console.line.powered = false;
                }
            });
        }
    };

    private void tick() {
        var server = ((ServerLevel) computer.getLevel()).getServer();
        var data = DispatchData.get(server);
        if (line == null) {
            var saved = data.lines.get(computer.identity());
            if (saved != null && (!saved.rack.equals(computer.identity()) || !computer.getBlockPos().equals(saved.pos) || !dimension().equals(saved.dimension))) {
                computer.renewIdentity();
            }
            line = data.lines.computeIfAbsent(computer.identity(), id -> {
                data.setDirty();
                return new DispatchData.Line(id, computer.owner(), dimension(), computer.getBlockPos());
            });
            for (var other : data.lines.values()) {
                if (other != line && other.rack.equals(line.computer) && other.route != null
                        && other.pos.equals(line.pos) && other.dimension.equals(line.dimension) && other.owner.equals(line.owner)) {
                    attach(other);
                }
            }
        }
        boolean supplied = computer.powered();
        each(console -> console.updatePower(data, supplied));
    }

    private void updatePower(DispatchData data, boolean supplied) {
        if (line.powered != supplied) {
            line.powered = supplied;
            if (!line.closedBlocks.isEmpty()) {
                LineDispatch.publishClosures(data);
            }
        }
    }

    private void powerLost() {
        if (line == null) {
            return;
        }
        line.powered = false;
        if (!line.closedBlocks.isEmpty() && computer.getLevel() instanceof ServerLevel server) {
            LineDispatch.publishClosures(DispatchData.get(server.getServer()));
        }
    }

    /**
     * A stopped computer holds every train of its line where it is (D19). The trains stay held after the computer starts again, until
     * the operator releases the whole line or one train at a time in the operation app (D24).
     */
    private void holdAll() {
        if (line == null || !line.enabled || line.route == null || !(computer.getLevel() instanceof ServerLevel server)) {
            return;
        }
        line.stopped = true;
        line.released.clear();
        var view = LineDispatch.views.get(line.route);
        if (view != null) {
            view.trains().stream().filter(member -> !member.calls().isEmpty() && LineDispatch.belongs(line, member.train()))
                .filter(member -> !RailServices.physical(line.route) || RailServices.mayControl(member.train().trainId(), line.route)
                    || DispatchPlans.belongs(member.train().trainId(), line))
                .forEach(member -> line.suspended.add(member.train().trainId()));
        }
        confirmPlayer = null;
        DispatchData.get(server.getServer()).setDirty();
    }

    /** "Resume line": releases every train the line holds, including those held when the computer stopped (D24). */
    void releaseLine() {
        line.stopped = false;
        line.suspended.clear();
        line.released.clear();
    }

    /** "Hold train" / "Resume train" for one train. While the whole line is held, it releases or holds that train alone (D24). */
    void toggleHold(UUID id) {
        if (line.stopped && !line.held.contains(id)) {
            if (line.released.remove(id)) {
                line.suspended.add(id);
            } else {
                line.released.add(id);
                line.suspended.remove(id);
            }
        } else if (!line.held.remove(id) && (!RailServices.physical(line.route) || RailServices.mayControl(id, line.route)
                || DispatchPlans.belongs(id, line))) {
            line.held.add(id);
        }
    }

    DispatchData.Line line() {
        return line;
    }

    private void removed() {
        if (computer.getLevel() instanceof ServerLevel server) {
            var data = DispatchData.get(server.getServer());
            var saved = data.lines.get(computer.identity());
            if (saved != null && computer.getBlockPos().equals(saved.pos) && dimension().equals(saved.dimension)) {
                data.lines.values().removeIf(value -> value.rack.equals(computer.identity())
                    && value.pos.equals(saved.pos) && value.dimension.equals(saved.dimension));
                additional.clear();
                LineDispatch.publishClosures(data);
                data.setDirty();
                DispatchTracks.invalidate();
            }
            line = null;
        }
    }

    private String dimension() {
        return computer.getLevel().dimension().location().toString();
    }

    public DispatchPanel panel() {
        if (line == null) {
            return DispatchPanel.EMPTY;
        }
        var view = line.route == null ? null : LineDispatch.views.get(line.route);
        var route = LineDispatch.routes.stream().filter(r -> r.id().equals(line.route)).findFirst().orElse(null);
        List<LineDispatch.Member> members = view == null ? List.of() : view.trains();
        var selected = selectedMember(members);
        var patterns = patterns(members);
        String pattern = pattern(members, patterns, selected);
        var calls = calls(members, pattern);
        if (selectedStation >= calls.size()) {
            selectedStation = -1;
        }
        var stops = new ArrayList<DispatchPanel.Stop>();
        for (int i = 0; i < calls.size(); i++) {
            var call = calls.get(i);
            long gap = LineDispatch.arrivalGap(line.computer, line.route, call.key());
            stops.add(new DispatchPanel.Stop(call.label(), call.station(),
                gap == LineDispatch.UNKNOWN ? -1 : gap / LineDispatch.TICKS, line.dwellOverride(call),
                selected == null && i == selectedStation));
        }
        var trains = new ArrayList<DispatchPanel.Train>();
        for (var member : members) {
            var info = member.train();
            var position = info.position();
            float map = DispatchPanel.OFF_MAP;
            if (!pattern.isEmpty() && pattern.equals(member.pattern()) && position.position() != null) {
                if (info.liveState() == de.mrjulsen.crn.core.train.LiveTrainState.AT_STATION && member.current() != null) {
                    map = index(calls, member.current().key());
                } else if (member.next() != null && position.distanceToNextStop() >= 0) {
                    int next = index(calls, member.next().key());
                    int duration = member.next().travelTicks();
                    if (next >= 0 && duration > 0 && member.next().arrival() != LineDispatch.UNKNOWN) {
                        map = next - Math.clamp((float) (member.next().arrival() - view.now()) / duration, 0, 1);
                    }
                }
                if (map < -1) {
                    map = DispatchPanel.OFF_MAP;
                }
            }
            if (line.route != null && RailServices.physical(line.route) && RailServices.managed(info.trainId())) {
                map = RailServices.project(info.trainId(), pattern);
            }
            var pos = position.position();
            String coordinates = pos == null || !dimension().equals(String.valueOf(position.dimension()))
                ? "" : pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
            boolean atStation = info.liveState() == de.mrjulsen.crn.core.train.LiveTrainState.AT_STATION;
            var stop = atStation && member.current() != null ? member.current() : member.next();
            UUID id = info.trainId();
            var next = member.next();
            var created = atStation ? com.simibubi.create.Create.RAILWAYS.trains.get(id) : null;
            int eta = atStation ? created == null ? -1 : LineDispatch.departureSeconds(created, computer.getLevel().getGameTime())
                : next == null || next.arrival() == LineDispatch.UNKNOWN ? -1
                : (int) Math.max(0, (next.arrival() - view.now()) / LineDispatch.TICKS);
            int delay = stop == null || stop.delay() == LineDispatch.UNKNOWN ? 0 : (int) Math.max(0, stop.delay() / LineDispatch.TICKS);
            String destination = info.destination().isKnown() ? info.destination().displayName() : "";
            DispatchPanel.Run run = DispatchPanel.Run.NONE;
            var service = RailServices.sign(id);
            if (service != null && (RailServices.physical(line.route) || DispatchPlans.route(id) != null)) {
                if (!service.destination().isEmpty()) {
                    destination = service.destination();
                }
                var options = member == selected && computer.getLevel() instanceof ServerLevel server
                    ? RailServices.choices(server.getServer(), id) : List.<String>of();
                String key = shownDestination(options);
                String choice = key.isEmpty() ? "" : RailServices.patternLabel(key);
                run = new DispatchPanel.Run(service.shortName(), service.section(), service.departures(), service.target(), service.period(),
                    service.unresolved(), service.pending(), choice, options.size(), service.singleTrack(), key.isEmpty() ? null : id, key,
                    service.color());
            }
            var protection = coordinates.isEmpty() ? DispatchPanel.Protection.NONE : LineDispatch.protection(id, computer.getLevel().getGameTime());
            trains.add(new DispatchPanel.Train(destination, map, LineDispatch.status(line, member, protection), coordinates,
                (int) Math.round(Math.abs(position.speed()) * 72), stop == null ? "" : stop.label(), atStation,
                eta, delay, line.enabled && line.holds(id), !member.calls().isEmpty() && LineDispatch.belongs(line, info),
                member == selected, protection, Math.clamp(info.carriageCount(), 0, 99), run, trainName(info)));
        }
        String status = !line.powered ? "offline" : route == null ? "choose" : !line.enabled ? "monitor"
            : line.stopped ? (!line.suspended.isEmpty() && trains.stream().anyMatch(train -> "held".equals(train.state()))
                && trains.stream().allMatch(train -> "held".equals(train.state()) || "outside".equals(train.state())) ? "held" : "stopping")
            : "running";
        var ids = members.stream().map(member -> member.train().trainId()).toList();
        var doors = computer.getLevel() instanceof ServerLevel server ? net.createtraincontrol.lcd.train.StationDoors.get(server.getServer()) : null;
        var legacy = !DispatchTracks.authored(line) && line.route != null && RailServices.physical(line.route)
            ? RailServices.diagram(line.route, ids, doors) : DispatchDiagram.EMPTY;
        var diagram = legacy.drawable() ? legacy : DispatchTracks.diagram(line, ids, doors);
        if (line.powered && line.enabled) {
            diagram = diagram.withClosures(line.closedBlocks);
        }
        var clock = net.createtraincontrol.lcd.compat.RailwaysNavigator.clock();
        String time = clock == null ? "" : String.format(java.util.Locale.ROOT, "%02d:%02d", clock.hour(), clock.minute());
        return new DispatchPanel(route == null ? "" : route.name(), route == null ? DispatchPanel.EMPTY.color() : route.color(), status, time,
            !LineDispatch.routes.isEmpty(), line.interval, line.enabled, line.stopped,
            confirmPlayer != null && computer.getLevel().getGameTime() <= confirmUntil, patterns.indexOf(pattern), patterns.size(), page,
            line.defaultDwell, List.copyOf(stops), List.copyOf(trains), diagram);
    }

    /** The train's name in Create, which the monitor shows as its train number. */
    private static String trainName(de.mrjulsen.crn.api.core.snapshot.TrainSnapshot info) {
        String name = info.trainName();
        return name == null ? "" : name.length() > 24 ? name.substring(0, 24) : name;
    }

    private static int index(List<LineDispatch.Call> calls, String key) {
        for (int i = 0; i < calls.size(); i++) {
            if (calls.get(i).key().equals(key)) {
                return i;
            }
        }
        return -100;
    }

    private LineDispatch.Member selectedMember(List<LineDispatch.Member> members) {
        if (selectedTrain == null) {
            return null;
        }
        for (var member : members) {
            if (selectedTrain.equals(member.train().trainId())) {
                return member;
            }
        }
        return null;
    }

    /** Distinct stopping patterns in Navigator's train order. */
    private List<String> patterns(List<LineDispatch.Member> members) {
        var patterns = new ArrayList<>(RailServices.patterns(line.route));
        if (computer.getLevel() instanceof ServerLevel server) {
            DispatchPlans.get(server.getServer()).services(line).forEach(plan -> patterns.add(DispatchPlans.pattern(plan)));
        }
        for (var member : members) {
            if (!member.pattern().isEmpty() && !patterns.contains(member.pattern())) {
                patterns.add(member.pattern());
            }
        }
        return patterns;
    }

    /** The map follows the selected train, otherwise the pattern chosen with the header arrows. */
    private String pattern(List<LineDispatch.Member> members, List<String> patterns, LineDispatch.Member selected) {
        String pattern;
        if (selected != null && !selected.pattern().isEmpty()) {
            pattern = selected.pattern();
            patternIndex = patterns.indexOf(pattern);
        } else if (patterns.isEmpty()) {
            pattern = "";
        } else {
            patternIndex = Math.floorMod(patternIndex, patterns.size());
            pattern = patterns.get(patternIndex);
        }
        if (!pattern.equals(shownPattern)) {
            shownPattern = pattern;
            selectedStation = -1;
        }
        return pattern;
    }

    private List<LineDispatch.Call> calls(List<LineDispatch.Member> members, String pattern) {
        for (var member : members) {
            if (!pattern.isEmpty() && pattern.equals(member.pattern())) {
                return member.calls();
            }
        }
        if (computer.getLevel() instanceof ServerLevel server) {
            for (var plan : DispatchPlans.get(server.getServer()).services(line)) {
                if (pattern.equals(DispatchPlans.pattern(plan))) {
                    return DispatchPlans.calls(plan, line);
                }
            }
        }
        return RailServices.emptyCalls(pattern);
    }

    /**
     * A right-click on the board, in blocks from the top-left corner of a board of the given size.
     */
    public void click(Player player, float x, float y, int width, int height, DispatchLayout.View display) {
        click(player, x, y, width, height, display, null);
    }

    void click(Player player, float x, float y, int width, int height, DispatchLayout.View display, BlockPos board) {
        if (!(computer.getLevel() instanceof ServerLevel server) || !player.mayBuild() || player.isSpectator()) {
            return;
        }
        var panel = panel();
        var layout = new DispatchLayout(panel, width, height, display);
        var hit = player.isShiftKeyDown() ? null : layout.hit(x, y);
        var block = player.isShiftKeyDown() ? layout.blockAt(x, y) : null;
        if (hit == null && block == null) {
            return;
        }
        boolean administrator = player.hasPermissions(2);
        if (computer.owner() == null && administrator) {
            computer.setOwner(player.getUUID());
        }
        boolean reopening = line != null && block != null && line.closedBlocks.contains(block);
        if (line == null || !line.powered && !reopening || !administrator && (line.admin || !player.getUUID().equals(computer.owner()))
                || !server.mayInteract(player, computer.getBlockPos())) {
            player.displayClientMessage(DispatchPanel.label(line == null || !line.powered ? "offline" : "permission"), true);
            return;
        }
        var data = DispatchData.get(server.getServer());
        if (block != null) {
            if (line.closedBlocks.remove(block)) {
                player.displayClientMessage(DispatchPanel.label("block_reopened"), true);
            } else {
                if (!line.enabled) {
                    player.displayClientMessage(DispatchPanel.label("block_inactive"), true);
                    return;
                }
                if (LineDispatch.blockClosed(block) || line.closedBlocks.size() >= 256) {
                    String reason = LineDispatch.blockClosed(block) ? "block_closed_elsewhere" : "block_limit";
                    player.displayClientMessage(DispatchPanel.label(reason), true);
                    return;
                }
                line.closedBlocks.add(block);
                player.displayClientMessage(DispatchPanel.label("block_closed"), true);
            }
            LineDispatch.publishClosures(data);
            data.setDirty();
            return;
        }
        var view = line.route == null ? null : LineDispatch.views.get(line.route);
        List<LineDispatch.Member> members = view == null ? List.of() : view.trains();
        var selected = selectedMember(members);
        var patterns = patterns(members);
        var calls = calls(members, pattern(members, patterns, selected));
        switch (hit.action()) {
            case LINE_PREVIOUS, LINE_NEXT -> {
                if ((board == null && line.enabled) || LineDispatch.routes.isEmpty()) {
                    return;
                }
                var choices = LineDispatch.routes;
                int change = hit.action() == DispatchLayout.Action.LINE_NEXT ? 1 : -1;
                int index = -1;
                for (int i = 0; i < choices.size(); i++) {
                    if (choices.get(i).id().equals(line.route)) {
                        index = i;
                        break;
                    }
                }
                UUID target = choices.get(index < 0 && change < 0 ? choices.size() - 1 : Math.floorMod(index + change, choices.size())).id();
                if (board != null) {
                    of(computer).select(data, board, display, target);
                    return;
                }
                line.route = target;
                DispatchTracks.invalidate();
                line.dwell.clear();
                data.adoptTargets(line);
                line.held.clear();
                line.suspended.clear();
                line.released.clear();
                line.closedBlocks.clear();
                LineDispatch.publishClosures(data);
                clearSelection();
                patternIndex = 0;
                page = 0;
            }
            case INTERVAL_DOWN, INTERVAL_UP -> line.interval = Math.clamp(
                line.interval + (hit.action() == DispatchLayout.Action.INTERVAL_UP ? 5 : -5), 15, 900);
            case CONTROL -> {
                if (line.route == null || line.stopped) {
                    return;
                }
                if (!line.enabled && data.lines.values().stream().anyMatch(other -> other != line && other.enabled
                        && other.dimension.equals(line.dimension) && line.route.equals(other.route))) {
                    player.displayClientMessage(DispatchPanel.label("duplicate"), true);
                    return;
                }
                line.enabled = !line.enabled;
                line.admin = line.enabled && administrator;
                if (!line.enabled) {
                    line.held.clear();
                }
                confirmPlayer = null;
            }
            case LINE_STOP -> {
                if (!line.enabled) {
                    return;
                }
                if (line.stopped || player.getUUID().equals(confirmPlayer) && computer.getLevel().getGameTime() <= confirmUntil) {
                    line.stopped = !line.stopped;
                    if (line.stopped) {
                        members.stream().filter(member -> !member.calls().isEmpty() && LineDispatch.belongs(line, member.train()))
                            .filter(member -> !RailServices.physical(line.route) || RailServices.mayControl(member.train().trainId(), line.route)
                                || DispatchPlans.belongs(member.train().trainId(), line))
                            .forEach(member -> line.suspended.add(member.train().trainId()));
                    } else {
                        releaseLine();
                    }
                    confirmPlayer = null;
                } else {
                    confirmPlayer = player.getUUID();
                    confirmUntil = computer.getLevel().getGameTime() + 100;
                }
            }
            case PATTERN_PREVIOUS, PATTERN_NEXT -> {
                if (patterns.size() < 2) {
                    return;
                }
                patternIndex = Math.floorMod(patternIndex + (hit.action() == DispatchLayout.Action.PATTERN_NEXT ? 1 : -1), patterns.size());
                clearSelection();
                page = 0;
            }
            case PAGE_PREVIOUS, PAGE_NEXT -> page = Math.clamp(layout.page + (hit.action() == DispatchLayout.Action.PAGE_NEXT ? 1 : -1),
                0, layout.pages - 1);
            case TRAIN -> {
                if (hit.index() < 0 || hit.index() >= members.size()) {
                    return;
                }
                var member = members.get(hit.index());
                if (member == selected) {
                    clearSelection();
                } else {
                    selectedTrain = member.train().trainId();
                    selectedStation = -1;
                    destinationChoice = "";
                    var train = panel.trains().get(hit.index());
                    if (layout.view == DispatchLayout.View.OPERATION && !member.pattern().isEmpty()) {
                        // Chosen on the control panel: each monitor turns to the page that shows the train.
                        page = DispatchPanel.FOLLOW_SELECTED;
                    } else if (!member.pattern().isEmpty() && member.pattern().equals(shownPattern) && train.onMap()) {
                        page = layout.pageOf(train.position());
                    } else if (!member.pattern().isEmpty()) {
                        // The map switches to the selected train's pattern on the next snapshot.
                        page = 0;
                    }
                }
            }
            case STATION -> {
                if (hit.index() < 0 || hit.index() >= calls.size()) {
                    return;
                }
                boolean same = selectedTrain == null && selectedStation == hit.index();
                clearSelection();
                selectedStation = same ? -1 : hit.index();
            }
            case DESTINATION_NEXT -> {
                if (selected == null || !line.enabled || !RailServices.physical(line.route)
                        || !LineDispatch.belongs(line, selected.train()) || !RailServices.mayControl(selected.train().trainId(), line.route)) {
                    return;
                }
                var options = RailServices.choices(server.getServer(), selected.train().trainId());
                if (!options.isEmpty()) {
                    destinationChoice = options.get((options.indexOf(shownDestination(options)) + 1) % options.size());
                }
            }
            case DESTINATION_QUEUE -> { }  // The client sends the displayed train and pattern IDs.
            case HOLD -> {
                if (selected == null || !line.enabled || !LineDispatch.belongs(line, selected.train()) || selected.calls().isEmpty()) {
                    return;
                }
                toggleHold(selected.train().trainId());
                confirmPlayer = null;
            }
            case DEPART -> {
                UUID id = selected == null ? null : selected.train().trainId();
                if (id == null || !line.enabled || !LineDispatch.belongs(line, selected.train()) || selected.calls().isEmpty() || line.holds(id)) {
                    return;
                }
                var train = com.simibubi.create.Create.RAILWAYS.trains.get(id);
                if (train != null) {
                    LineDispatch.forceDeparture(train);
                }
                confirmPlayer = null;
            }
            case LINE_DWELL_DOWN, LINE_DWELL_UP -> line.defaultDwell = Math.clamp(
                line.defaultDwell + (hit.action() == DispatchLayout.Action.LINE_DWELL_UP ? 5 : -5), 0, 300);
            case DWELL_DOWN, DWELL_UP -> {
                if (selected != null || selectedStation < 0 || selectedStation >= calls.size()) {
                    return;
                }
                var call = calls.get(selectedStation);
                line.dwell.put(call.key(), Math.clamp(line.dwellFor(call) + (hit.action() == DispatchLayout.Action.DWELL_UP ? 5 : -5), 0, 300));
            }
            case DWELL_RESET -> {
                if (selected != null || selectedStation < 0 || selectedStation >= calls.size()) {
                    return;
                }
                line.clearDwell(calls.get(selectedStation));
            }
            case CLEAR, MAP -> {
                if (selectedTrain == null && selectedStation < 0) {
                    return;
                }
                clearSelection();
            }
            case SERVICE_SETUP -> { } // The linked board supplies the authenticated interaction position.
        }
        data.shareTargets(line);
        data.setDirty();
    }

    public com.google.gson.JsonObject serviceSettings(Player player, String stationQuery, String trainQuery) {
        if (!(computer.getLevel() instanceof ServerLevel server) || !computer.mayOperate(player) || line == null || line.route == null
                || line.admin && !player.hasPermissions(2)) {
            return null;
        }
        return DispatchPlans.get(server.getServer()).snapshot(line, player, selectedTrain, stationQuery, trainQuery);
    }

    public Status editService(Player player, long revision, String action, com.google.gson.JsonObject input) {
        if (!(computer.getLevel() instanceof ServerLevel server) || !computer.mayOperate(player) || line == null || line.route == null
                || line.admin && !player.hasPermissions(2) || !input.has("routeId")
                || !line.route.toString().equals(input.get("routeId").getAsString())) {
            return Status.INVALID;
        }
        var data = DispatchPlans.get(server.getServer());
        var dispatch = DispatchData.get(server.getServer());
        Status result = data.edit(dispatch, line, player, revision, action, input);
        data.publish(dispatch);
        return result;
    }

    public com.google.gson.JsonObject trackPreview(Player player, com.google.gson.JsonObject input) {
        if (!(computer.getLevel() instanceof ServerLevel server) || !computer.mayOperate(player) || line == null || line.route == null
                || line.admin && !player.hasPermissions(2) || !line.route.toString().equals(input.get("routeId").getAsString())) {
            return new com.google.gson.JsonObject();
        }
        return DispatchPlans.get(server.getServer()).trackPreview(line, input.getAsJsonObject("track"));
    }

    private String shownDestination(List<String> options) {
        return options.contains(destinationChoice) ? destinationChoice : options.isEmpty() ? "" : options.getFirst();
    }

    public boolean queueDestination(Player player, UUID train, String key) {
        if (!(computer.getLevel() instanceof ServerLevel server) || !player.mayBuild() || player.isSpectator() || !computer.mayOperate(player)
                || line == null || !line.powered || !line.enabled || !train.equals(selectedTrain)
                || line.admin && !player.hasPermissions(2) || !RailServices.physical(line.route) || !RailServices.mayControl(train, line.route)) {
            return false;
        }
        var view = LineDispatch.views.get(line.route);
        return view != null && view.trains().stream().anyMatch(member -> train.equals(member.train().trainId()) && LineDispatch.belongs(line, member.train()))
            && RailServices.queue(server.getServer(), train, key, player.getUUID(), player.hasPermissions(2));
    }

    private void clearSelection() {
        selectedTrain = null;
        selectedStation = -1;
        destinationChoice = "";
    }
}
