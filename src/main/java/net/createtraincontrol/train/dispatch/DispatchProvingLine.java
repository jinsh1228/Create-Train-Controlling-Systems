package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.registry.CTBlocks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;
import com.mojang.logging.LogUtils;

import de.mrjulsen.crn.data.schedule.instruction.TravelSectionInstruction;
import de.mrjulsen.crn.data.settings.GlobalSettings;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createfrontier.registry.FSBlocks;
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
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * Opt-in proving run for the automatic dispatch control ({@code -PdispatchProving}, dedicated server in a fresh flat
 * world). It builds a one-way loop of native Create track with block signals and four stations, assembles three
 * diesel trains bunched together on a Navigator line, and measures the arrival intervals at every station: first
 * with the control off, then with it on at two target intervals. Never runs in ordinary saves.
 */
public final class DispatchProvingLine {
    private static final int Y = -60, LENGTH = 640, RADIUS = 64, WIDTH = 2 * RADIUS + 32;
    private static final String[] STOPS = {"Proving A", "Proving B", "Proving C", "Proving D"};
    private static final int LINE_DWELL = 20, B_DWELL = 35;
    private static final int[] YARDS = {40, 120, 200};
    private static final List<StationBlockEntity> STATIONS = new ArrayList<>();
    private static final Map<BlockPos, String> NAMES = new HashMap<>();
    private static final List<Train> TRAINS = new ArrayList<>();
    /** Phases: name, control on, target arrival interval in seconds, length in ticks, action (0 none, 1 hold train 2, 2 stop line). */
    private static final List<Object[]> PHASES = phases();

    /**
     * {@code -PdispatchProving.targets=110,90} runs only the warm-up and one control-on phase of 30,000 ticks per target
     * (seconds), to look at a single target without the phases before it.
     */
    private static List<Object[]> phases() {
        String targets = System.getProperty("createtraincontrol.dispatchProving.targets");
        if (targets == null || targets.isBlank()) {
            return List.of(
                new Object[] {"warm-up", false, 0, 6000, 0},
                new Object[] {"control off", false, 0, 16000, 0},
                new Object[] {"control on, 90 s, stop 20 s (B 35 s)", true, 90, 30000, 0},
                new Object[] {"control on, 110 s", true, 110, 30000, 0},
                new Object[] {"control on, 70 s (shorter than 3 trains allow with these stops)", true, 70, 20000, 0},
                new Object[] {"hold train 2 only", true, 90, 6000, 1},
                new Object[] {"stop the whole line", true, 90, 6000, 2},
                new Object[] {"resume", true, 90, 8000, 0},
                new Object[] {"after recovery, 90 s", true, 90, 20000, 0});
        }
        var list = new ArrayList<Object[]>();
        list.add(new Object[] {"warm-up", false, 0, 6000, 0});
        for (String target : targets.split(",")) {
            list.add(new Object[] {"control on, " + target.trim() + " s", true, Integer.parseInt(target.trim()), 40000, 0});
        }
        return list;
    }
    private static final Map<String, List<Double>> DWELLS = new HashMap<>();
    private static final Map<UUID, Long> ARRIVED_AT = new HashMap<>();
    private static final double[] PACE = new double[3];
    private static final int[] SAMPLES = new int[3], SLOWED = new int[3], STILL = new int[3];
    private static final Map<UUID, String> AT = new HashMap<>();
    private static final Map<String, List<long[]>> ARRIVALS = new HashMap<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int ticks, phase = -1;
    private static long phaseStart;
    private static boolean built, assembled, scheduled;
    private static DispatchData.Line line;

    private DispatchProvingLine() {}

    public static boolean enabled() {
        return Boolean.getBoolean("createtraincontrol.dispatchProving");
    }

    public static void tick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        ticks++;
        if (!built && ticks == 40) {
            build(level);
            built = true;
            return;
        }
        if (built && !assembled && ticks >= 140 && ticks % 20 == 0) {
            if (STATIONS.stream().anyMatch(station -> station.getStation() == null)) {
                return;
            }
            STATIONS.forEach(station -> station.updateName(NAMES.get(station.getBlockPos())));
            for (int i = 0; i < YARDS.length; i++) {
                assemble(level, i);
            }
            assembled = true;
            return;
        }
        if (assembled && !scheduled && ticks >= 220) {
            schedule(level);
            scheduled = true;
            level.getServer().tickRateManager().setTickRate(Integer.getInteger("createtraincontrol.dispatchProving.rate", 1000));
            nextPhase(level);
            return;
        }
        if (!scheduled) {
            return;
        }
        line.powered = true;
        observe(level);
        if (level.getGameTime() % 20 == 0) {
            for (int i = 0; i < TRAINS.size(); i++) {
                double pace = LineDispatch.state(TRAINS.get(i).id)[0];
                PACE[i] = Math.min(PACE[i], pace);
                SAMPLES[i]++;
                if (pace < .99) {
                    SLOWED[i]++;
                }
                if (Math.abs(TRAINS.get(i).speed) < 1e-3) {
                    STILL[i]++;
                }
            }
        }
        if (level.getGameTime() % 2000 == 0) {
            LogUtils.getLogger().info("DISPATCH PROVING   blocks: {}", blocks());
            // Fuel is not under test: report it, then keep every tank full so a long run never stalls for diesel.
            var diesel = BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel"));
            for (Train train : TRAINS) {
                LogUtils.getLogger().info("DISPATCH PROVING status {}: speed={} km/h, fuel={} mB, station={}", train.name.getString(),
                    Math.round(Math.abs(train.speed) * 72), Math.round(net.createtraincontrol.train.TrainDieselFuel.available(level, train)),
                    train.getCurrentStation() == null ? "-" : train.getCurrentStation().name);
                LogUtils.getLogger().info("DISPATCH PROVING   state {}: {}", train.name.getString(), diagnose(train));
                for (var carriage : train.carriages) {
                    if (carriage.storage != null) {
                        carriage.storage.getFluids().storages.values()
                            .forEach(storage -> storage.fill(new FluidStack(diesel, 16_000), IFluidHandler.FluidAction.EXECUTE));
                    }
                }
            }
        }
        var current = PHASES.get(phase);
        if (level.getGameTime() - phaseStart >= (int) current[3]) {
            summarize(level, current);
            if (phase + 1 >= PHASES.size()) {
                REPORT.forEach(text -> LogUtils.getLogger().info(text));
                LogUtils.getLogger().info("DISPATCH PROVING DONE");
                level.getServer().halt(false);
                return;
            }
            nextPhase(level);
        }
    }

    /** What a train is doing, for finding out why it is not moving. */
    static String diagnose(Train train) {
        var navigation = train.navigation;
        var state = net.createtraincontrol.train.TrainTraction.state(train);
        String drive = state == null ? "no state" : String.format("maxSpeed=%.2f potential=%.0fW mech=%.0fW pattern=%.2f braking=%s holding=%s controlPower=%s air=%.0f cut=%s compressors=%d ratedDiesel=%.0f",
            state.maximumSpeed, state.potentialWatts, state.mechanicalWatts, state.protection.pattern(), state.protection.braking(),
            state.release.holding(), state.controlPower, state.air.mainReservoir(), state.air.powerCut(), state.compressors, state.ratedDiesel);
        return String.format("derailed=%s speed=%.3f targetSpeed=%.3f throttle=%.2f, destination=%s %.0f blocks, signal=%s (%d ticks), "
                + "schedule state=%s paused=%s entry=%d, pace=%.2f, %s",
            train.derailed, train.speed, train.targetSpeed, train.throttle,
            navigation.destination == null ? "-" : navigation.destination.name, navigation.distanceToDestination,
            navigation.waitingForSignal == null ? "-" : navigation.waitingForSignal.getFirst().toString().substring(0, 4),
            navigation.ticksWaitingForSignal, train.runtime.state, train.runtime.paused, train.runtime.currentEntry,
            LineDispatch.state(train.id)[0], drive);
    }

    /** Every signal block that holds a train or a reservation, and the boundary each train waits at. */
    static String blocks() {
        return blocks(TRAINS);
    }

    static String blocks(java.util.Collection<Train> trains) {
        var text = new StringBuilder();
        for (var group : Create.RAILWAYS.signalEdgeGroups.values()) {
            if (group.trains.isEmpty() && group.reserved == null) {
                continue;
            }
            text.append(String.format("[%s trains=%s reservedBy=%s] ", group.id.toString().substring(0, 4),
                group.trains.stream().map(train -> train.name.getString()).toList(),
                group.reserved == null ? "-" : group.reserved.id.toString().substring(0, 4)));
        }
        for (Train train : trains) {
            if (train.navigation.waitingForSignal != null) {
                var id = train.navigation.waitingForSignal.getFirst();
                for (var graph : Create.RAILWAYS.trackNetworks.values()) {
                    var boundary = graph.getPoint(com.simibubi.create.content.trains.graph.EdgePointType.SIGNAL, id);
                    if (boundary != null) {
                        text.append(String.format("%s waits at %s (groups %s/%s) ", train.name.getString(), id.toString().substring(0, 4),
                            boundary.groups.getFirst().toString().substring(0, 4), boundary.groups.getSecond().toString().substring(0, 4)));
                    }
                }
            }
        }
        return text.toString();
    }

    private static void nextPhase(ServerLevel level) {
        phase++;
        phaseStart = level.getGameTime();
        var current = PHASES.get(phase);
        line.enabled = (boolean) current[1];
        if ((int) current[2] > 0) {
            line.interval = (int) current[2];
        }
        if (line.enabled && line.defaultDwell == 0) {
            // The line-wide target stop time, and a longer stop of its own at station B.
            line.defaultDwell = LINE_DWELL;
            var view = LineDispatch.views.get(line.route);
            if (view != null && !view.trains().isEmpty()) {
                view.trains().getFirst().calls().stream().filter(call -> call.station().equals(STOPS[1]))
                    .forEach(call -> line.dwell.put(call.key(), B_DWELL));
            }
            LogUtils.getLogger().info("DISPATCH PROVING dwell: default {} s, overrides {}", line.defaultDwell, line.dwell);
        }
        line.held.clear();
        if ((int) current[4] == 1) {
            line.held.add(TRAINS.get(1).id);
        }
        if ((int) current[4] == 2) {
            line.stopped = true;
            LineDispatch.views.getOrDefault(line.route, new LineDispatch.RouteView(null, List.of(), 0)).trains()
                .forEach(member -> line.suspended.add(member.train().trainId()));
        } else if (line.stopped) {
            line.stopped = false;
            line.suspended.clear();
        }
        java.util.Arrays.fill(PACE, 1);
        java.util.Arrays.fill(SAMPLES, 0);
        java.util.Arrays.fill(SLOWED, 0);
        java.util.Arrays.fill(STILL, 0);
        DWELLS.clear();
        DispatchData.get(level.getServer()).setDirty();
        LogUtils.getLogger().info("DISPATCH PROVING phase {} at tick {}: control={}, interval={} s", current[0], phaseStart, line.enabled, line.interval);
    }

    /** Records each arrival at a proving stop, with the train and game tick. */
    private static void observe(ServerLevel level) {
        for (Train train : TRAINS) {
            var station = train.getCurrentStation();
            String name = station == null ? null : station.name;
            String before = AT.get(train.id);
            if (name != null && !name.equals(before)) {
                ARRIVED_AT.put(train.id, level.getGameTime());
            }
            if (name == null && before != null && ARRIVED_AT.containsKey(train.id) && List.of(STOPS).contains(before)) {
                long arrival = ARRIVED_AT.get(train.id);
                long dwell = level.getGameTime() - arrival;
                if (line.enabled && arrival >= phaseStart) {
                    int minimum = before.equals(STOPS[1]) ? B_DWELL : LINE_DWELL;
                    if (dwell < minimum * LineDispatch.TICKS) {
                        throw new IllegalStateException("Proving train " + train.name.getString() + " left " + before
                            + " after " + dwell + " ticks, below the " + minimum + " s target");
                    }
                }
                DWELLS.computeIfAbsent(before, key -> new ArrayList<>()).add(dwell / 20.0);
            }
            if (name != null && !name.equals(before) && List.of(STOPS).contains(name)) {
                ARRIVALS.computeIfAbsent(name, key -> new ArrayList<>()).add(new long[] {level.getGameTime(), TRAINS.indexOf(train)});
                LogUtils.getLogger().info("DISPATCH PROVING arrive {} {} at {} (phase {})", train.name.getString(), name, level.getGameTime(), PHASES.get(phase)[0]);
            }
            if (name == null && before != null) {
                LogUtils.getLogger().info("DISPATCH PROVING depart {} {} at {}", train.name.getString(), before, level.getGameTime());
            }
            if (name == null) {
                AT.remove(train.id);
            } else {
                AT.put(train.id, name);
            }
        }
    }

    private static void summarize(ServerLevel level, Object[] current) {
        long from = phaseStart, to = level.getGameTime();
        int target = (int) current[2];
        var all = new ArrayList<Double>();
        var lines = new ArrayList<String>();
        for (String stop : STOPS) {
            var arrivals = ARRIVALS.getOrDefault(stop, List.of());
            var gaps = new ArrayList<Double>();
            for (int i = 1; i < arrivals.size(); i++) {
                if (arrivals.get(i)[0] >= from && arrivals.get(i)[0] < to) {
                    gaps.add((arrivals.get(i)[0] - arrivals.get(i - 1)[0]) / 20.0);
                }
            }
            all.addAll(gaps);
            var dwells = DWELLS.getOrDefault(stop, List.of());
            lines.add(String.format("  %s: %s; stop time mean=%.1f s (n=%d)", stop, stats(gaps, target),
                dwells.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN), dwells.size()));
        }
        REPORT.add(String.format("DISPATCH PROVING RESULT [%s] %d ticks: all stops %s", current[0], to - from, stats(all, target)));
        REPORT.addAll(lines);
        for (int i = 0; i < TRAINS.size(); i++) {
            REPORT.add(String.format("  %s: slowed between stations %d%% of the time (lowest pace %.2f), standing still %d%%",
                TRAINS.get(i).name.getString(), SAMPLES[i] == 0 ? 0 : 100 * SLOWED[i] / SAMPLES[i], PACE[i],
                SAMPLES[i] == 0 ? 0 : 100 * STILL[i] / SAMPLES[i]));
        }
    }

    private static String stats(List<Double> gaps, int target) {
        if (gaps.isEmpty()) {
            return "no arrivals";
        }
        double mean = gaps.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double sd = Math.sqrt(gaps.stream().mapToDouble(g -> (g - mean) * (g - mean)).sum() / gaps.size());
        double min = gaps.stream().mapToDouble(Double::doubleValue).min().orElse(0), max = gaps.stream().mapToDouble(Double::doubleValue).max().orElse(0);
        String deviation = target <= 0 ? "" : String.format(", mean |gap-target|=%.1f s, within ±10%%=%d/%d", gaps.stream().mapToDouble(g -> Math.abs(g - target)).average().orElse(0),
            gaps.stream().filter(g -> Math.abs(g - target) <= target * .1).count(), gaps.size());
        return String.format("n=%d mean=%.1f s sd=%.1f min=%.1f max=%.1f%s", gaps.size(), mean, sd, min, max, deviation);
    }

    // ---- line ----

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
        curve(level, new BlockPos(LENGTH, Y, 0), Direction.EAST, new BlockPos(LENGTH + RADIUS, Y, RADIUS), Direction.NORTH);
        curve(level, new BlockPos(LENGTH + RADIUS, Y, WIDTH - RADIUS), Direction.SOUTH, new BlockPos(LENGTH, Y, WIDTH), Direction.EAST);
        curve(level, new BlockPos(0, Y, WIDTH), Direction.WEST, new BlockPos(-RADIUS, Y, WIDTH - RADIUS), Direction.SOUTH);
        curve(level, new BlockPos(-RADIUS, Y, RADIUS), Direction.NORTH, new BlockPos(0, Y, 0), Direction.WEST);
        station(level, 360, 0, false, STOPS[0]);
        station(level, 600, 0, false, STOPS[1]);
        station(level, 520, WIDTH, true, STOPS[2]);
        station(level, 200, WIDTH, true, STOPS[3]);
        for (int i = 0; i < YARDS.length; i++) {
            station(level, YARDS[i], 0, true, "Proving yard " + (i + 1));
        }
        // Block signals so bunched trains follow each other safely.
        for (int x = 20; x < LENGTH; x += 80) {
            signal(level, x, 0, false);
            signal(level, x + 40, WIDTH, true);
        }
        LogUtils.getLogger().info("DISPATCH PROVING built a {}-block loop with {} stations", 2 * LENGTH + 2 * (WIDTH - 2 * RADIUS) + 4 * Math.PI / 2 * RADIUS,
            STATIONS.size());
    }

    private static void assemble(ServerLevel level, int index) {
        int x0 = YARDS[index];
        var station = (StationBlockEntity) level.getBlockEntity(new BlockPos(x0, Y, -4));
        if (station.getAssemblyDirection() != Direction.EAST) {
            throw new IllegalStateException("Unexpected assembly direction " + station.getAssemblyDirection());
        }
        for (int x = 1; x <= 7; x++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlock(new BlockPos(x0 + x, Y + 1, dz), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            }
        }
        for (int x : new int[] {1, 7}) {
            level.setBlock(new BlockPos(x0 + x, Y + 1, 0), AllBlocks.SMALL_BOGEY.getDefaultState()
                .setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.X), 3);
        }
        underfloor(level, new BlockPos(x0 + 3, Y + 1, 0), CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        // Without a compressor the main reservoir only empties and, below 640 kPa, the drive cuts out for good (docs/train-air-brake.md).
        underfloor(level, new BlockPos(x0 + 2, Y + 1, 0), CTBlocks.UNDERFLOOR_COMPRESSOR.get().defaultBlockState());
        var tank = underfloor(level, new BlockPos(x0 + 4, Y + 1, 0), CTBlocks.UNDERFLOOR_TANK.get().defaultBlockState());
        var diesel = BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel"));
        tank.tank().fill(new FluidStack(diesel, 16_000), IFluidHandler.FluidAction.EXECUTE);
        var conductor = AllBlocks.BLAZE_BURNER.getDefaultState().setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SMOULDERING);
        level.setBlock(new BlockPos(x0 + 2, Y + 2, 0), conductor, 3);
        level.setBlock(new BlockPos(x0 + 1, Y + 2, 0), AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), 3);
        level.setBlock(new BlockPos(x0 + 6, Y + 2, 0), conductor, 3);
        level.setBlock(new BlockPos(x0 + 7, Y + 2, 0), AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST), 3);
        var glue = new SuperGlueEntity(level, SuperGlueEntity.span(new BlockPos(x0 + 1, Y + 1, -1), new BlockPos(x0 + 7, Y + 2, 1)));
        level.addFreshEntity(glue);
        station.enterAssemblyMode(null);
        station.assemble(null);
        station.exitAssemblyMode();
        var train = station.getStation().getPresentTrain();
        if (train == null) {
            throw new IllegalStateException("Proving train " + index + " did not assemble");
        }
        train.name = Component.literal("Proving " + (index + 1));
        glue.discard();
        TRAINS.add(train);
    }

    private static void schedule(ServerLevel level) {
        var settings = GlobalSettings.getInstance();
        var route = settings.createOrGetTrainLine("Proving Loop");
        for (Train train : TRAINS) {
            List<ScheduleEntry> entries = new ArrayList<>();
            var section = new TravelSectionInstruction();
            section.getData().putUUID(TravelSectionInstruction.NBT_TRAIN_LINE, route.getId());
            section.getData().putBoolean(TravelSectionInstruction.NBT_USABLE, true);
            entries.add(new ScheduleEntry(section, List.of()));
            for (String stop : STOPS) {
                var instruction = new DestinationInstruction();
                instruction.getData().putString("Text", stop);
                var delay = new ScheduledDelay();
                delay.getData().putInt("Value", 5);
                entries.add(new ScheduleEntry(instruction, List.of(List.of(delay))));
            }
            train.runtime.setSchedule(new Schedule(entries, true, 0), false);
        }
        var data = DispatchData.get(level.getServer());
        line = new DispatchData.Line(UUID.randomUUID(), TRAINS.getFirst().owner == null ? new UUID(0, 0) : TRAINS.getFirst().owner,
            level.dimension().location().toString(), BlockPos.ZERO);
        line.route = route.getId();
        line.admin = true;
        line.powered = true;
        data.lines.put(line.computer, line);
        data.setDirty();
        LogUtils.getLogger().info("DISPATCH PROVING scheduled {} trains on Navigator line {}", TRAINS.size(), route.getId());
    }

    // ---- building helpers (native Create track, after the long railway world builder) ----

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

    private static void curve(ServerLevel level, BlockPos first, Direction outwardFirst, BlockPos second, Direction outwardSecond) {
        for (var pair : List.of(Map.entry(first, outwardFirst), Map.entry(second, outwardSecond))) {
            bed(level, pair.getKey());
            level.setBlock(pair.getKey(), AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE,
                pair.getValue().getAxis() == Direction.Axis.X ? TrackShape.XO : TrackShape.ZO).setValue(TrackBlock.HAS_BE, true), 3);
        }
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
        STATIONS.add(station);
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
