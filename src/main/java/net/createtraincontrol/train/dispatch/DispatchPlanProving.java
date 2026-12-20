package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.registry.CTBlocks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;

import de.mrjulsen.crn.data.settings.GlobalSettings;
import de.mrjulsen.crn.data.settings.StationTag;
import de.mrjulsen.crn.data.settings.TagName;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload.Status;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * Opt-in proving run for the dispatch plans ({@code -PdispatchPlanProving}, dedicated server in a fresh flat world): real
 * Create track, signals, stations and diesel trains driven by plans saved through {@link DispatchPlans}, not by the
 * configuration file. One-way loop with stations Alpha and Beta and, between them, the three-platform station Mid
 * (main track and a passing track on each side, every track a signal block of its own, platform ranks 1, 2 and 3).
 * Services of three priorities share the loop. Every arrival and departure is logged for tools/dispatch-proving-report.py.
 * Never runs in ordinary saves.
 */
public final class DispatchPlanProving {
    private static final int Y = -60, LENGTH = "through".equals(System.getProperty("createtraincontrol.dispatchPlanProving.scenario")) ? 760 : 640, RADIUS = 64, WIDTH = 2 * RADIUS + 32;
    /** Eastbound yard platforms; each train stands west of its platform, so it is built facing east. */
    private static final int[] YARDS = {28, 58, 88, 118};
    /** Train name, service, and the yard it is assembled at. Locals first at the front. */
    private static final String[][] FLEET = java.util.Arrays.stream(System.getProperty("createtraincontrol.dispatchPlanProving.fleet",
        "Local-1,Rapid-1,Special-1,Local-2").split(",")).map(name -> new String[] {name, name.substring(0, name.indexOf('-'))}).toArray(String[][]::new);
    private static final Map<String, Integer> PRIORITY = priorities(System.getProperty("createtraincontrol.dispatchPlanProving.priorities", "Local=0,Rapid=10,Special=20"));

    private static Map<String, Integer> priorities(String spec) {
        var result = new HashMap<String, Integer>();
        for (String part : spec.split(",")) {
            var pair = part.strip().split("=");
            result.put(pair[0], Integer.parseInt(pair[1]));
        }
        return Map.copyOf(result);
    }

    private static final Map<String, StationBlockEntity> STATIONS = new LinkedHashMap<>();
    private static final Map<BlockPos, String> NAMES = new HashMap<>();
    private static final List<Train> TRAINS = new ArrayList<>();
    private static final List<String> RELEASE_ORDER = List.of(System.getProperty("createtraincontrol.dispatchPlanProving.order", "Local-2,Special-1,Rapid-1,Local-1").split(","));
    private static final Map<Train, Object[]> PENDING = new LinkedHashMap<>();
    private static final Map<UUID, Long> AT_SINCE = new HashMap<>();
    /** The schedule each train was given, to put back after an "unschedule" disturbance. */
    private static final Map<UUID, Schedule> SCHEDULES = new HashMap<>();
    private static final Map<UUID, Long> LAST_EVENT = new HashMap<>();
    private static final Map<UUID, Integer> ARRIVALS = new HashMap<>();
    /** Disturbances: kind:train:start:length, comma separated. */
    private record Chaos(String kind, String train, long start, long length) { }
    private static final List<Chaos> CHAOS = new ArrayList<>();
    private static final java.util.Set<UUID> PASSING = new java.util.HashSet<>();
    private static final Map<UUID, String> AT = new HashMap<>();
    private static final Map<UUID, Long> STILL = new HashMap<>();
    private static int ticks;
    private static long started;
    private static final Map<UUID, String> STATES = new HashMap<>();
    private static boolean built, assembled, configured, reported;
    private static DispatchData.Line line, branch;

    private DispatchPlanProving() { }

    public static boolean enabled() {
        return Boolean.getBoolean("createtraincontrol.dispatchPlanProving");
    }

    private static String scenario() {
        return System.getProperty("createtraincontrol.dispatchPlanProving.scenario", "passing");
    }

    public static void tick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (reported) {
            return;
        }
        ticks++;
        if (!built && ticks == 40) {
            build(level);
            built = true;
            return;
        }
        if (built && !assembled && ticks >= 140 && ticks % 20 == 0) {
            if (STATIONS.values().stream().anyMatch(station -> station.getStation() == null)) {
                return;
            }
            STATIONS.values().forEach(station -> station.updateName(NAMES.get(station.getBlockPos())));
            for (int i = 0; i < FLEET.length; i++) {
                assemble(level, i);
            }
            assembled = true;
            return;
        }
        if (assembled && !configured && ticks >= 220) {
            configure(level);
            configured = true;
            started = level.getGameTime();
            level.getServer().tickRateManager().setTickRate(Integer.getInteger("createtraincontrol.dispatchPlanProving.rate", 1000));
            return;
        }
        if (!configured) {
            return;
        }
        line.powered = true;
        line.enabled = true;
        PENDING.entrySet().removeIf(entry -> {
            if (level.getGameTime() < (Long) entry.getValue()[0]) {
                return false;
            }
            entry.getKey().runtime.setSchedule((Schedule) entry.getValue()[1], false);
            return true;
        });
        stretchMid();
        disturb(level);
        observe(level);
        if (level.getGameTime() - started >= Long.getLong("createtraincontrol.dispatchPlanProving.ticks", 24_000)) {
            reported = true;
            summarize(level);
            LogUtils.getLogger().info("DISPATCH PLAN PROVING DONE");
            level.getServer().halt(false);
        }
    }

    private static final Map<UUID, String> STATION_NAMES = new HashMap<>();
    private static boolean stretched;

    /** Gives the calls at Mid a stop time of their own ({@code .midDwell}, seconds) once the line view lists them. */
    private static void stretchMid() {
        int seconds = Integer.getInteger("createtraincontrol.dispatchPlanProving.midDwell", -1);
        if (stretched || seconds < 0 || line == null) {
            return;
        }
        var view = LineDispatch.views.get(line.route);
        if (view == null || view.trains().isEmpty() || view.trains().stream().anyMatch(member -> member.calls().isEmpty())) {
            return;
        }
        stretched = true;
        view.trains().forEach(member -> member.calls().stream().filter(call -> call.station().startsWith("Mid")).forEach(call -> line.dwell.put(call.key(), seconds)));
        LogUtils.getLogger().info("DISPATCH PLAN PROVING stop time at Mid {} s: {}", seconds, line.dwell);
    }

    /**
     * Disturbances for the irregular-operation checks. hold: a driver takes the train manually and stops it where it is
     * (Create's manual tick, which the dispatch forecasts leave out); unschedule: the timetable is taken off the train and
     * put back later; pause: the schedule is paused (a late departure).
     */
    private static void disturb(ServerLevel level) {
        if (CHAOS.isEmpty()) {
            for (String spec : System.getProperty("createtraincontrol.dispatchPlanProving.chaos", "").split(",")) {
                var part = spec.strip().split(":");
                if (part.length == 4) {
                    CHAOS.add(new Chaos(part[0], part[1], Long.parseLong(part[2]), Long.parseLong(part[3])));
                }
            }
            if (CHAOS.isEmpty()) {
                CHAOS.add(new Chaos("none", "", Long.MAX_VALUE, 0));
            }
        }
        long at = level.getGameTime() - started;
        for (var chaos : CHAOS) {
            var train = TRAINS.stream().filter(candidate -> candidate.name.getString().equals(chaos.train())).findFirst().orElse(null);
            if (train == null || at < chaos.start() || at > chaos.start() + chaos.length()) {
                continue;
            }
            switch (chaos.kind()) {
                case "hold" -> {
                    train.targetSpeed = 0;
                    train.approachTargetSpeed(1);
                    // A driver braking hard: about a second from walking pace, a few seconds from line speed.
                    train.speed = Math.signum(train.speed) * Math.max(0, Math.abs(train.speed) - .02);
                    train.manualTick = true;
                }
                case "unschedule" -> {
                    if (at == chaos.start()) {
                        train.runtime.discardSchedule();
                        train.navigation.cancelNavigation();
                    }
                }
                case "pause" -> train.runtime.paused = true;
                // The branch computer loses power / is switched off while its window lasts.
                case "poweroff" -> { if (branch != null) { branch.powered = false; } }
                case "stopbranch" -> { if (branch != null) { branch.enabled = false; } }
                default -> { }
            }
            if (at % 100 == 0) {
                var where = train.carriages.getFirst().getLeadingPoint().getPosition(train.graph);
                LogUtils.getLogger().info("DISPATCH PLAN PROVING CHAOS t={} {} {} speed={} x={} z={}", at, chaos.kind(), train.name.getString(),
                    Math.round(train.speed * 720) / 10d, Math.round(where.x), Math.round(where.z));
            }
            if (at == chaos.start()) {
                LogUtils.getLogger().info("DISPATCH PLAN PROVING CHAOS t={} {} {} begins at {} ({} ticks)", at, chaos.kind(), train.name.getString(),
                    train.getCurrentStation() == null ? "line" : train.getCurrentStation().name, chaos.length());
            }
        }
        for (var chaos : CHAOS) {
            var train = TRAINS.stream().filter(candidate -> candidate.name.getString().equals(chaos.train())).findFirst().orElse(null);
            if (train != null && at == chaos.start() + chaos.length() + 1) {
                switch (chaos.kind()) {
                    case "unschedule" -> train.runtime.setSchedule(SCHEDULES.get(train.id), false);
                    case "pause" -> train.runtime.paused = false;
                    case "poweroff" -> { if (branch != null) { branch.powered = true; } }
                    case "stopbranch" -> { if (branch != null) { branch.enabled = true; } }
                    default -> { }
                }
                LogUtils.getLogger().info("DISPATCH PLAN PROVING CHAOS t={} {} {} ends", at, chaos.kind(), train.name.getString());
            }
        }
    }

    private static void summarize(ServerLevel level) {
        long at = level.getGameTime() - started;
        boolean ok = true;
        for (var train : TRAINS) {
            long last = LAST_EVENT.getOrDefault(train.id, 0L);
            boolean moved = at - last < 3_000;
            ok &= !train.derailed && moved;
            LogUtils.getLogger().info("DISPATCH PLAN PROVING SUMMARY {}: arrivals={} lastEventAgo={} derailed={} at={}", train.name.getString(),
                ARRIVALS.getOrDefault(train.id, 0), at - last, train.derailed, train.getCurrentStation() == null ? "line" : train.getCurrentStation().name);
        }
        LogUtils.getLogger().info("DISPATCH PLAN PROVING VERDICT {}", ok ? "PASS" : "FAIL");
    }

    private static final Map<String, UUID> TAGS = new HashMap<>();
    private static final Map<UUID, String> SHOWN = new HashMap<>();
    private static final net.createtraincontrol.lcd.train.StationNames NAMES_LCD = new net.createtraincontrol.lcd.train.StationNames();
    private static final Map<UUID, net.createtraincontrol.lcd.train.TrainJourney> JOURNEYS = new HashMap<>();

    /**
     * What the players see for the trains of the through service, whenever one changes where it stands or runs: both lines'
     * monitors (stations, trains, the labelled continuations), the departure boards of the junction and branch stations, and the
     * train's own LCD data. {@code displays=true}.
     */
    private static void inspect(ServerLevel level, long at) {
        if (!Boolean.getBoolean("createtraincontrol.dispatchPlanProving.displays") || at % 20 != 0) {
            return;
        }
        for (var train : TRAINS) {
            if (!service(train).equals("Spur")) {
                continue;
            }
            var station = train.getCurrentStation();
            String key = station != null ? "at " + station.name : train.navigation.destination != null ? "to " + train.navigation.destination.name : "?";
            if (key.equals(SHOWN.put(train.id, key))) {
                continue;
            }
            var ids = TRAINS.stream().map(other -> other.id).toList();
            var log = LogUtils.getLogger();
            log.info("DISPLAYS t={} {} {}", at, train.name.getString(), key);
            for (var each : java.util.Arrays.asList(line, branch)) {
                if (each == null) {
                    continue;
                }
                var diagram = DispatchTracks.diagram(each, ids);
                log.info("DISPLAYS monitor {}: stations={} platforms={} marks={} continuations={}", each == line ? "main" : "branch", diagram.stations(),
                    diagram.platforms().stream().map(platform -> platform.name()).toList(), diagram.marks(), diagram.continuations());
                var view = LineDispatch.views.get(each.route);
                if (view != null) {
                    log.info("DISPLAYS monitor {} trains: {}", each == line ? "main" : "branch", view.trains().stream().map(member -> net.createtraincontrol.train.dispatch.DispatchPlanProving.nameOf(member.train().trainId())
                        + "[" + member.pattern() + " cur=" + (member.current() == null ? "-" : member.current().station())
                        + " next=" + (member.next() == null ? "-" : member.next().station()) + "]").toList());
                }
            }
            for (String name : List.of("Alpha", "Beta", "Spur")) {
                var board = net.createtraincontrol.lcd.train.StationBoards.load(new net.createtraincontrol.lcd.train.StationTarget("tag", TAGS.get(name).toString(), "1"), NAMES_LCD);
                var rows = new java.util.ArrayList<String>();
                for (var row : board.getAsJsonArray("entries")) {
                    var entry = row.getAsJsonObject();
                    rows.add(brief(entry, 260));
                }
                log.info("DISPLAYS board {} status={} now={} entries={}", name, board.get("status"), board.get("now"), rows);
            }
            var snapshot = net.createtraincontrol.lcd.train.TrainSnapshot.create(train, JOURNEYS.computeIfAbsent(train.id,
                ignored -> new net.createtraincontrol.lcd.train.TrainJourney()), level.getGameTime(), new net.createtraincontrol.lcd.train.StationDoors(), NAMES_LCD);
            log.info("DISPLAYS car LCD {}: service={} line={} destination={} current={} next={} status={} stops={}", train.name.getString(),
                snapshot.get("service"), snapshot.get("line"), snapshot.get("destination"), snapshot.get("currentStation"),
                snapshot.get("nextStation") == null || snapshot.get("nextStation").isJsonNull() ? null : snapshot.getAsJsonObject("nextStation").get("name"),
                snapshot.get("status"), snapshot.get("stops") == null ? null : brief(snapshot.getAsJsonArray("stops"), 500));
        }
    }

    static String nameOf(UUID id) {
        return TRAINS.stream().filter(train -> train.id.equals(id)).map(train -> train.name.getString()).findFirst().orElse(String.valueOf(id));
    }

    private static String brief(com.google.gson.JsonElement json, int limit) {
        String text = json.toString();
        return text.length() <= limit ? text : text.substring(0, limit) + "...(" + text.length() + ")";
    }

    private static void observe(ServerLevel level) {
        long at = level.getGameTime() - started;
        inspect(level, at);
        for (int i = 0; i < TRAINS.size(); i++) {
            var train = TRAINS.get(i);
            var station = train.getCurrentStation();
            String here = station == null ? null : station.name;
            String before = AT.get(train.id);
            if (!java.util.Objects.equals(here, before)) {
                LogUtils.getLogger().info("DISPATCH PLAN PROVING EVENT t={} {} {} {}", at, train.name.getString(), here == null ? "depart" : "arrive",
                    here == null ? before : here);
                LAST_EVENT.put(train.id, at);
                if (here != null) {
                    ARRIVALS.merge(train.id, 1, Integer::sum);
                }
                if (here == null) {
                    AT.remove(train.id);
                } else {
                    AT.put(train.id, here);
                }
            }
            var head = train.graph == null || train.carriages.isEmpty() ? null : train.carriages.getFirst().getLeadingPoint().getPosition(train.graph);
            if (head != null) {
                boolean inside = head.x >= 360 && head.x <= 400;
                if (inside && PASSING.add(train.id)) {
                    LogUtils.getLogger().info("DISPATCH PLAN PROVING EVENT t={} {} pass Mid x={}", at, train.name.getString(), Math.round(head.x));
                } else if (!inside && Math.abs(head.x - 380) > 40) {
                    PASSING.remove(train.id);
                }
            }
            if (station != null && Boolean.getBoolean("createtraincontrol.dispatchPlanProving.decisions") && at % 10 == 0 && !service(train).equals("Special")) {
                var hold = DispatchPlans.priorityHold(train);
                var others = new StringBuilder();
                for (var other : TRAINS) {
                    if (other != train && !service(other).equals("Local")) {
                        others.append(String.format(" %s[%s dest=%s %.0f blocks, %d km/h]", other.name.getString(),
                            other.getCurrentStation() == null ? "-" : other.getCurrentStation().name,
                            other.navigation.destination == null ? "-" : other.navigation.destination.name, other.navigation.distanceToDestination,
                            Math.round(Math.abs(other.speed) * 72)));
                    }
                }
                String enter = station.name.equals("Alpha") ? " enter-Mid=" + DispatchOvertakes.decision(train, 1, true)
                    .map(value -> STATION_NAMES.getOrDefault(value.berth(), "?") + " passing " + value.passing()).orElse("none") : "";
                LogUtils.getLogger().info("DISPATCH PLAN PROVING STAND t={} {} at {}: hold={}{}{}", at, train.name.getString(), station.name,
                    hold.map(value -> "until " + value.release()).orElse("none"), enter, others);
            }
            if (station != null) {
                String state = LineDispatch.holdingState(train);
                if (!state.equals(STATES.put(train.id, state))) {
                    LogUtils.getLogger().info("DISPATCH PLAN PROVING STATE t={} {} at {}: line={} priorityHold={}", at, train.name.getString(),
                        station.name, state, DispatchPlans.priorityHold(train).map(value -> "until " + value.release()).orElse("none"));
                }
                long dwelt = AT_SINCE.computeIfAbsent(train.id, ignored -> at);
                if (at - dwelt >= 500 && (at - dwelt) % 100 == 0) {
                    LogUtils.getLogger().info("DISPATCH PLAN PROVING HELD t={} {} at {} for {} ticks: line={} priorityHold={} state={}", at, train.name.getString(),
                        station.name, at - dwelt, LineDispatch.holdingState(train), DispatchPlans.priorityHold(train).isPresent(),
                        train.runtime.state);
                }
            } else {
                AT_SINCE.remove(train.id);
            }
            if (station == null && Math.abs(train.speed) < .01 && !train.derailed) {
                long since = STILL.merge(train.id, 1L, Long::sum);
                if (since % 300 == 0) {
                    LogUtils.getLogger().info("DISPATCH PLAN PROVING STALL t={} {} {} ticks: {} || {}", at, train.name.getString(), since,
                        DispatchProvingLine.diagnose(train), DispatchProvingLine.blocks(TRAINS));
                }
            } else {
                STILL.remove(train.id);
            }
        }
        if (Boolean.getBoolean("createtraincontrol.dispatchPlanProving.decisions") && level.getGameTime() % 40 == 0) {
            for (var train : TRAINS) {
                if (!service(train).equals("Local") || train.getCurrentStation() != null || train.navigation.destination == null) {
                    continue;
                }
                var decision = DispatchOvertakes.decision(train, 1, true);
                var others = new StringBuilder();
                for (var other : TRAINS) {
                    if (other != train && !service(other).equals("Local")) {
                        others.append(String.format(" %s[%s dest=%s %.0f blocks, %d km/h]", other.name.getString(),
                            other.getCurrentStation() == null ? "-" : other.getCurrentStation().name,
                            other.navigation.destination == null ? "-" : other.navigation.destination.name, other.navigation.distanceToDestination,
                            Math.round(Math.abs(other.speed) * 72)));
                    }
                }
                LogUtils.getLogger().info("DISPATCH PLAN PROVING DECISION t={} {} dest={} {} blocks: refuge={}{}", at, train.name.getString(),
                    train.navigation.destination.name, Math.round(train.navigation.distanceToDestination),
                    decision.map(value -> value.berth().toString().substring(0, 4) + " passing " + value.passing()).orElse("none"), others);
            }
        }
        if (level.getGameTime() % 2000 == 0) {
            var diesel = BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel"));
            for (Train train : TRAINS) {
                LogUtils.getLogger().info("DISPATCH PLAN PROVING status {}: {} km/h, station={}, entry={}, schedule={}, derailed={}", train.name.getString(),
                    Math.round(Math.abs(train.speed) * 72), train.getCurrentStation() == null ? "-" : train.getCurrentStation().name,
                    train.runtime.currentEntry, train.runtime.schedule == null ? 0 : train.runtime.schedule.entries.size(), train.derailed);
                for (var carriage : train.carriages) {
                    if (carriage.storage != null) {
                        carriage.storage.getFluids().storages.values()
                            .forEach(storage -> storage.fill(new FluidStack(diesel, 16_000), IFluidHandler.FluidAction.EXECUTE));
                    }
                }
            }
        }
    }

    // ---- world ----

    private static void build(ServerLevel level) {
        command(level, "gamerule doDaylightCycle false");
        command(level, "gamerule doWeatherCycle false");
        command(level, "gamerule doMobSpawning false");
        command(level, "weather clear");
        // A clockwise loop: east along z=0, south, west along z=WIDTH, north, joined by four 90 degree curves.
        straight(level, 0, 0, LENGTH, 0);
        straight(level, LENGTH + RADIUS, RADIUS, LENGTH + RADIUS, WIDTH - RADIUS);
        straight(level, LENGTH, WIDTH, 0, WIDTH);
        straight(level, -RADIUS, WIDTH - RADIUS, -RADIUS, RADIUS);
        corner(level, new BlockPos(LENGTH, Y, 0), Direction.EAST, new BlockPos(LENGTH + RADIUS, Y, RADIUS), Direction.NORTH);
        corner(level, new BlockPos(LENGTH + RADIUS, Y, WIDTH - RADIUS), Direction.SOUTH, new BlockPos(LENGTH, Y, WIDTH), Direction.EAST);
        corner(level, new BlockPos(0, Y, WIDTH), Direction.WEST, new BlockPos(-RADIUS, Y, WIDTH - RADIUS), Direction.SOUTH);
        corner(level, new BlockPos(-RADIUS, Y, RADIUS), Direction.NORTH, new BlockPos(0, Y, 0), Direction.WEST);
        // Mid: a passing track on each side of the main track, leaving and rejoining it by S-curves.
        straight(level, 302, -6, 462, -6);
        straight(level, 322, 6, 442, 6);
        turnout(level, 270, 0, 302, -6);
        turnout(level, 290, 0, 322, 6);
        turnout(level, 462, -6, 494, 0);
        turnout(level, 442, 6, 474, 0);
        station(level, 170, 0, false, "Alpha");
        station(level, 380, 0, false, "Mid 1");
        station(level, 380, -6, false, "Mid 2");
        station(level, 380, 6, false, "Mid 3");
        station(level, 580, 0, false, "Beta");
        for (int i = 0; i < YARDS.length; i++) {
            station(level, YARDS[i], 0, false, "Plan yard " + (i + 1));
        }
        // Eastbound signals stand south of their track. Every track of Mid is a block of its own between its entry and exit signals.
        // The yard trains stand in blocks of their own, so they cannot run into each other while they pull out.
        for (int x : new int[] {40, 70, 100, 150, 215, 250, 335, 455, 520, 540, 615}) {
            signal(level, x, 0, false);
        }
        signal(level, 310, -6, false);
        signal(level, 450, -6, false);
        signal(level, 330, 6, false);
        signal(level, 430, 6, false);
        for (int x = 60; x < LENGTH; x += 80) {
            signal(level, x, WIDTH, true);
        }
        if (scenario().equals("through")) {
            // A branch beside the main track east of Beta: the station Spur on its own track, left and rejoined by S-curves.
            straight(level, 662, 6, 700, 6);
            turnout(level, 630, 0, 662, 6);
            turnout(level, 700, 6, 732, 0);
            station(level, 680, 6, false, "Spur");
            signal(level, 666, 0, false);
            signal(level, 666, 6, false);
            signal(level, 696, 6, false);
            signal(level, 704, 0, false);
            signal(level, 745, 0, false);
        }
        LogUtils.getLogger().info("DISPATCH PLAN PROVING built the loop and Mid with {} stations", STATIONS.size());
    }

    private static void assemble(ServerLevel level, int index) {
        int x0 = YARDS[index];
        var station = (StationBlockEntity) level.getBlockEntity(new BlockPos(x0, Y, 4));
        var direction = station.getAssemblyDirection();
        if (direction != Direction.WEST) {
            throw new IllegalStateException("Unexpected assembly direction " + direction);
        }
        int step = direction.getStepX();
        for (int x = 1; x <= 7; x++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlock(new BlockPos(x0 + step * x, Y + 1, dz), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            }
        }
        for (int x : new int[] {1, 7}) {
            level.setBlock(new BlockPos(x0 + step * x, Y + 1, 0), AllBlocks.SMALL_BOGEY.getDefaultState()
                .setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.X), 3);
        }
        underfloor(level, new BlockPos(x0 + step * 3, Y + 1, 0), CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        underfloor(level, new BlockPos(x0 + step * 2, Y + 1, 0), CTBlocks.UNDERFLOOR_COMPRESSOR.get().defaultBlockState());
        var tank = underfloor(level, new BlockPos(x0 + step * 4, Y + 1, 0), CTBlocks.UNDERFLOOR_TANK.get().defaultBlockState());
        var diesel = BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel"));
        tank.tank().fill(new FluidStack(diesel, 16_000), IFluidHandler.FluidAction.EXECUTE);
        var conductor = AllBlocks.BLAZE_BURNER.getDefaultState().setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SMOULDERING);
        level.setBlock(new BlockPos(x0 + step * 2, Y + 2, 0), conductor, 3);
        level.setBlock(new BlockPos(x0 + step, Y + 2, 0), AllBlocks.TRAIN_CONTROLS.getDefaultState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, direction), 3);
        level.setBlock(new BlockPos(x0 + step * 6, Y + 2, 0), conductor, 3);
        level.setBlock(new BlockPos(x0 + step * 7, Y + 2, 0), AllBlocks.TRAIN_CONTROLS.getDefaultState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, direction.getOpposite()), 3);
        var glue = new SuperGlueEntity(level, SuperGlueEntity.span(new BlockPos(x0 + step, Y + 1, -1), new BlockPos(x0 + step * 7, Y + 2, 1)));
        level.addFreshEntity(glue);
        station.enterAssemblyMode(null);
        station.assemble(null);
        station.exitAssemblyMode();
        var train = station.getStation().getPresentTrain();
        if (train == null) {
            throw new IllegalStateException("Plan proving train " + index + " did not assemble");
        }
        train.name = Component.literal(FLEET[index][0]);
        // A double-ended train would take the short way back over the one-way loop, against the signals; this one only runs forwards.
        train.doubleEnded = false;
        glue.discard();
        TRAINS.add(train);
    }

    // ---- plans ----

    private static void configure(ServerLevel level) {
        var server = level.getServer();
        var owner = new UUID(0, 1);
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "PlanProving"));
        var navigator = GlobalSettings.getInstance();
        var route = navigator.createOrGetTrainLine("Plan Proving Loop");
        var data = DispatchData.get(server);
        line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = route.getId();
        line.admin = true;
        line.powered = true;
        line.enabled = true;
        line.defaultDwell = Integer.getInteger("createtraincontrol.dispatchPlanProving.dwell", 20);
        data.lines.put(line.computer, line);
        if (scenario().equals("through")) {
            branch = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
            branch.route = navigator.createOrGetTrainLine("Plan Proving Branch").getId();
            branch.admin = true;
            branch.powered = true;
            branch.enabled = true;
            branch.defaultDwell = line.defaultDwell;
            data.lines.put(branch.computer, branch);
        }
        data.setDirty();
        var saved = DispatchPlans.get(server);
        // Station tags group the platforms of one station; the infos are the platform numbers.
        TAGS.put("Alpha", navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName("Alpha"), player, Map.of("Alpha", new StationTag.StationInfo("1")))).getId());
        navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName("Mid"), player, Map.of("Mid 1", new StationTag.StationInfo("1"),
            "Mid 2", new StationTag.StationInfo("2"), "Mid 3", new StationTag.StationInfo("3"))));
        TAGS.put("Beta", navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName("Beta"), player, Map.of("Beta", new StationTag.StationInfo("1")))).getId());
        DispatchTracks.refresh(data, saved, level.getGameTime());
        var alpha = STATIONS.get("Alpha").getStation();
        var mid = List.of(STATIONS.get("Mid 1").getStation(), STATIONS.get("Mid 2").getStation(), STATIONS.get("Mid 3").getStation());
        mid.forEach(platform -> STATION_NAMES.put(platform.id, platform.name));
        var beta = STATIONS.get("Beta").getStation();
        if (branch != null) {
            TAGS.put("Spur", navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName("Spur"), player, Map.of("Spur", new StationTag.StationInfo("1")))).getId());
            DispatchTracks.refresh(data, saved, level.getGameTime());
        }
        for (int rank = 1; rank <= 3; rank++) {
            var setting = new JsonObject();
            setting.addProperty("station", mid.get(rank - 1).id.toString());
            setting.addProperty("rank", rank == 3 && scenario().equals("three") && !Boolean.getBoolean("createtraincontrol.dispatchPlanProving.spare") ? 2 : rank);
            log("platform rank " + mid.get(rank - 1).name + "=" + rank, saved.edit(line, player, saved.revision(line), "platform_rank", setting));
        }
        track(saved, player, List.of(alpha.id), mid.stream().map(station -> station.id).toList(), DispatchTracks.Mode.DOUBLE, null);
        track(saved, player, mid.stream().map(station -> station.id).toList(), List.of(beta.id), DispatchTracks.Mode.DOUBLE, null);
        track(saved, player, List.of(beta.id), List.of(alpha.id), DispatchTracks.Mode.DOUBLE, null);
        if (scenario().equals("passing") || scenario().equals("three") || scenario().equals("through")) {
            // The special (and in "passing" the rapid) runs through Mid on whichever track is free: a section of their own from end to end.
            track(saved, player, List.of(alpha.id), List.of(beta.id), DispatchTracks.Mode.THROUGH, new BlockPos(380, Y, 0));
        }
        if (branch != null) {
            var spur = STATIONS.get("Spur").getStation();
            track(branch, saved, player, List.of(beta.id), List.of(spur.id), DispatchTracks.Mode.DOUBLE, null);
            track(branch, saved, player, List.of(spur.id), List.of(alpha.id), DispatchTracks.Mode.DOUBLE, null);
        }
        DispatchTracks.refresh(data, saved, level.getGameTime());
        var plans = new LinkedHashMap<String, List<UUID>>();
        boolean passing = scenario().equals("passing") || scenario().equals("through");
        boolean three = scenario().equals("three");
        plans.put("Local", List.of(alpha.id, mid.getFirst().id, beta.id));
        plans.put("Rapid", passing ? List.of(alpha.id, beta.id) : List.of(alpha.id, mid.getFirst().id, beta.id));
        plans.put("Special", passing || three ? List.of(alpha.id, beta.id) : List.of(alpha.id, mid.getFirst().id, beta.id));
        // Any further service named in the priorities calls at Mid like the local does.
        PRIORITY.keySet().stream().filter(service -> !plans.containsKey(service)).sorted().forEach(service -> plans.put(service,
            service.equals("Spur") && branch != null ? List.of(alpha.id, mid.getFirst().id, beta.id, STATIONS.get("Spur").getStation().id)
                : List.of(alpha.id, mid.getFirst().id, beta.id)));
        plans.forEach((service, stops) -> {
            var input = new JsonObject();
            input.addProperty("service", service);
            input.addProperty("color", service.equals("Local") ? "32ab70" : service.equals("Rapid") ? "e04a8a" : "3070e0");
            input.addProperty("priority", Integer.toString(PRIORITY.get(service)));
            var array = new JsonArray();
            stops.forEach(id -> array.add(id.toString()));
            input.add("stops", array);
            if (service.equals("Spur") && branch != null) {
                // From Beta on, the branch's computer governs the train: Beta to Spur and Spur back to Alpha.
                var outgoing = new JsonObject();
                var link = new JsonObject();
                link.addProperty("id", branch.computer.toString());
                link.addProperty("route", branch.route.toString());
                outgoing.add("2", link);
                outgoing.add("3", link);
                input.add("outgoing", outgoing);
            }
            log("save " + service, saved.edit(line, player, saved.revision(line), "save", input));
        });
        for (var train : TRAINS) {
            train.owner = owner;
            String service = service(train);
            var plan = saved.definitions(line).stream().filter(candidate -> candidate.service().equals(service)).findFirst().orElse(null);
            if (plan == null) {
                LogUtils.getLogger().error("DISPATCH PLAN PROVING no plan {} for {}", service, train.name.getString());
                continue;
            }
            var assignment = new JsonObject();
            assignment.addProperty("id", plan.id().toString());
            assignment.addProperty("train", train.id.toString());
            log("assign " + train.name.getString(), saved.edit(line, player, saved.revision(line), "assign", assignment));
            // The schedule a player writes: just the instruction that hands the train to the plan.
            var schedule = new Schedule();
            schedule.cyclic = true;
            schedule.entries.add(new ScheduleEntry(new DispatchFollowInstruction(), List.of()));
            SCHEDULES.put(train.id, schedule);
            long release = Long.getLong("createtraincontrol.dispatchPlanProving.release", 0);
            if (release <= 0) {
                train.runtime.setSchedule(schedule, false);
            } else {
                // Release the trains one after another, nearest to Alpha first, so a priority train can follow a local.
                PENDING.put(train, new Object[] {level.getGameTime() + release * RELEASE_ORDER.indexOf(train.name.getString()), schedule});
            }
        }
        saved.publish(data);
        LogUtils.getLogger().info("DISPATCH PLAN PROVING configured scenario={} plans={} trains={}", scenario(), saved.definitions(line).size(), TRAINS.size());
    }

    private static String service(Train train) {
        for (var entry : FLEET) {
            if (entry[0].equals(train.name.getString())) {
                return entry[1];
            }
        }
        return "Local";
    }

    private static void track(DispatchPlans saved, net.minecraft.world.entity.player.Player player, List<UUID> from, List<UUID> to,
                              DispatchTracks.Mode mode, BlockPos via) {
        track(line, saved, player, from, to, mode, via);
    }

    private static void track(DispatchData.Line line, DispatchPlans saved, net.minecraft.world.entity.player.Player player, List<UUID> from,
                              List<UUID> to, DispatchTracks.Mode mode, BlockPos via) {
        var setting = new JsonObject();
        setting.add("track", new DispatchTracks.Section(UUID.randomUUID(), from, to, mode, via, true, Map.of(), List.of(), Map.of()).json());
        log("track " + mode + " " + from.size() + "->" + to.size(), saved.edit(line, player, saved.revision(line), "track_save", setting));
    }

    private static void log(String what, Status status) {
        LogUtils.getLogger().info("DISPATCH PLAN PROVING {}: {}", what, status);
    }

    // ---- building helpers (native Create track, after the dispatch proving line) ----

    private static void command(ServerLevel level, String text) {
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withSuppressedOutput(), text);
    }

    private static void bed(ServerLevel level, BlockPos pos) {
        ChunkPos chunk = new ChunkPos(pos);
        level.setChunkForced(chunk.x, chunk.z, true);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlock(pos.offset(dx, -1, dz), Blocks.GRAVEL.defaultBlockState(), 2);
            }
        }
    }

    private static void straight(ServerLevel level, int x1, int z1, int x2, int z2) {
        int length = Math.abs(x2 - x1) + Math.abs(z2 - z1);
        for (int n = 0; n <= length; n++) {
            var pos = new BlockPos(x1 + Integer.signum(x2 - x1) * n, Y, z1 + Integer.signum(z2 - z1) * n);
            bed(level, pos);
            level.setBlock(pos, AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, z1 == z2 ? TrackShape.XO : TrackShape.ZO), 3);
        }
    }

    private static void corner(ServerLevel level, BlockPos first, Direction outwardFirst, BlockPos second, Direction outwardSecond) {
        for (var pair : List.of(Map.entry(first, outwardFirst), Map.entry(second, outwardSecond))) {
            bed(level, pair.getKey());
            level.setBlock(pair.getKey(), AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE,
                pair.getValue().getAxis() == Direction.Axis.X ? TrackShape.XO : TrackShape.ZO).setValue(TrackBlock.HAS_BE, true), 3);
        }
        connect(level, first, outwardFirst, second, outwardSecond);
    }

    /** An S-shaped turnout from {@code (x1, z1)} eastwards to {@code (x2, z2)}, both on straight east–west track. */
    private static void turnout(ServerLevel level, int x1, int z1, int x2, int z2) {
        BlockPos first = new BlockPos(x1, Y, z1), second = new BlockPos(x2, Y, z2);
        for (var pos : List.of(first, second)) {
            bed(level, pos);
            var state = level.getBlockState(pos);
            if (!state.is(AllBlocks.TRACK.get()) || !state.getValue(TrackBlock.HAS_BE)) {
                level.setBlock(pos, AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO).setValue(TrackBlock.HAS_BE, true), 3);
            }
        }
        connect(level, first, Direction.EAST, second, Direction.WEST);
    }

    private static void connect(ServerLevel level, BlockPos first, Direction outwardFirst, BlockPos second, Direction outwardSecond) {
        var track = (TrackBlock) AllBlocks.TRACK.get();
        Vec3 axisA = Vec3.atLowerCornerOf(outwardFirst.getNormal()), axisB = Vec3.atLowerCornerOf(outwardSecond.getNormal());
        var connection = new BezierConnection(Couple.create(first, second),
            Couple.create(track.getCurveStart(level, first, level.getBlockState(first), axisA), track.getCurveStart(level, second, level.getBlockState(second), axisB)),
            Couple.create(axisA, axisB), Couple.create(new Vec3(0, 1, 0), new Vec3(0, 1, 0)), true, false, TrackMaterial.ANDESITE);
        int count = (int) Math.ceil(connection.getLength() * 2);
        for (int n = 0; n <= count; n++) {
            bed(level, BlockPos.containing(connection.getPosition((double) n / count)));
        }
        ((TrackBlockEntity) level.getBlockEntity(first)).addConnection(connection);
        ((TrackBlockEntity) level.getBlockEntity(second)).addConnection(connection.secondary());
    }

    /** A station on an X-axis track; {@code positive} serves westbound trains, otherwise eastbound ones. */
    private static void station(ServerLevel level, int x, int z, boolean positive, String name) {
        BlockPos target = new BlockPos(x, Y, z), pos = target.offset(0, 0, positive ? -4 : 4);
        level.setBlock(pos.below(), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
        level.setBlock(pos, AllBlocks.TRACK_STATION.getDefaultState(), 3);
        var station = (StationBlockEntity) level.getBlockEntity(pos);
        var tag = new CompoundTag();
        tag.put("TargetTrack", NbtUtils.writeBlockPos(target.subtract(pos)));
        tag.putBoolean("TargetDirection", positive);
        tag.putBoolean("Ortho", true);
        station.edgePoint.read(tag, level.registryAccess(), false);
        station.setChanged();
        NAMES.put(pos, name);
        STATIONS.put(name, station);
    }

    private static void signal(ServerLevel level, int x, int z, boolean positive) {
        BlockPos target = new BlockPos(x, Y, z), pos = target.offset(0, 0, positive ? -2 : 2);
        level.setBlock(pos.below(), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
        level.setBlock(pos, AllBlocks.TRACK_SIGNAL.getDefaultState(), 3);
        var signal = (com.simibubi.create.content.trains.signal.SignalBlockEntity) level.getBlockEntity(pos);
        var tag = new CompoundTag();
        tag.put("TargetTrack", NbtUtils.writeBlockPos(target.subtract(pos)));
        tag.putBoolean("TargetDirection", positive);
        tag.putBoolean("Ortho", true);
        signal.edgePoint.read(tag, level.registryAccess(), false);
        signal.setChanged();
    }

    private static UnderfloorBlockEntity underfloor(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        level.setBlock(pos, state, 3);
        var equipment = (UnderfloorBlockEntity) level.getBlockEntity(pos);
        equipment.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
        equipment.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
        return equipment;
    }
}
