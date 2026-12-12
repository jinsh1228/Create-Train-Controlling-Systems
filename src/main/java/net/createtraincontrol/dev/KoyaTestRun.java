package net.createtraincontrol.dev;

import net.createtraincontrol.registry.CTBlocks;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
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
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Verification run of the Koya / Semboku world ({@code -PkoyaWorld=test} on a copy of the saved world): assembles
 * 2-car trains from the design's test list, runs their loops concurrently and reports stops, voltage and stalls.
 */
public final class KoyaTestRun {
    private static final int CARS = 2, CAR_LENGTH = 12, GAP = 3;
    private static JsonObject design;
    private static int ticks, stage;
    private static long stageTick;
    private static final Set<Long> CHUNKS = new HashSet<>();
    private static final List<Train> TRAINS = new ArrayList<>();
    private static final List<JsonObject> SPECS = new ArrayList<>();
    private static final List<Map<String, Integer>> STOPS = new ArrayList<>();
    private static final List<String> LAST_STATION = new ArrayList<>();
    private static final double[] MIN_VOLT = new double[8], MAX_SPEED = new double[8];
    private static final int[] STILL = new int[8], LONGEST_STILL = new int[8];
    private static final Map<String, StationBlockEntity> BY_NAME = new HashMap<>();
    private static final Map<String, JsonObject> STATION_JSON = new LinkedHashMap<>();
    private static long finishTicks, startNanos;
    private static final List<String> FIT_ERRORS = new ArrayList<>();
    private static double worstMspt;
    private static final Map<String, double[]> FIT = new LinkedHashMap<>();

    private KoyaTestRun() { }

    private static void command(ServerLevel level, String text) {
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withSuppressedOutput(), text);
    }

    private static void load(ServerLevel level, int x, int z) {
        ChunkPos chunk = new ChunkPos(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
        if (CHUNKS.add(chunk.toLong())) {
            level.setChunkForced(chunk.x, chunk.z, true);
        }
    }

    private static void loadBox(ServerLevel level, int x0, int z0, int x1, int z1) {
        for (int cx = Math.floorDiv(Math.min(x0, x1) - 2, 16); cx <= Math.floorDiv(Math.max(x0, x1) + 2, 16); cx++) {
            for (int cz = Math.floorDiv(Math.min(z0, z1) - 2, 16); cz <= Math.floorDiv(Math.max(z0, z1) + 2, 16); cz++) {
                load(level, cx * 16, cz * 16);
            }
        }
    }

    public static void tick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        ticks++;
        var log = LogUtils.getLogger();
        switch (stage) {
            case 0 -> {
                if (ticks < 40) {
                    return;
                }
                try {
                    design = JsonParser.parseString(Files.readString(Path.of(System.getProperty("createtraincontrol.koyaDesign")), StandardCharsets.UTF_8)).getAsJsonObject();
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
                command(level, "gamerule doDaylightCycle false");
                command(level, "gamerule doMobSpawning false");
                for (JsonElement e : design.getAsJsonArray("runs")) {
                    JsonArray r = e.getAsJsonArray();
                    boolean z = "z".equals(r.get(0).getAsString());
                    int fixed = r.get(1).getAsInt(), a = r.get(2).getAsInt(), b = r.get(3).getAsInt();
                    if (z) { loadBox(level, fixed - 24, a, fixed + 24, b); } else { loadBox(level, a, fixed - 24, b, fixed + 24); }
                }
                for (JsonElement e : design.getAsJsonArray("beziers")) {
                    JsonArray b = e.getAsJsonArray();
                    loadBox(level, b.get(0).getAsInt() - 8, b.get(2).getAsInt() - 8, b.get(5).getAsInt() + 8, b.get(7).getAsInt() + 8);
                }
                log.info("KOYA TEST forced {} chunks", CHUNKS.size());
                stage = 1;
                stageTick = ticks;
            }
            case 1 -> {
                if (ticks - stageTick < 200) {
                    return;
                }
                for (JsonElement e : design.getAsJsonArray("stations")) {
                    JsonObject s = e.getAsJsonObject();
                    BlockPos at = new BlockPos(s.get("sx").getAsInt(), s.get("sy").getAsInt(), s.get("sz").getAsInt());
                    if (level.getBlockEntity(at) instanceof StationBlockEntity station) {
                        BY_NAME.put(s.get("name").getAsString(), station);
                        STATION_JSON.put(s.get("name").getAsString(), s);
                    } else {
                        throw new IllegalStateException("No station block at " + at + " for " + s.get("name").getAsString());
                    }
                }
                log.info("KOYA TEST found {} station blocks; graphs={}", BY_NAME.size(), Create.RAILWAYS.trackNetworks.size());
                for (var graph : Create.RAILWAYS.trackNetworks.values()) {
                    List<String> inGraph = new ArrayList<>();
                    for (var point : graph.getPoints(com.simibubi.create.content.trains.graph.EdgePointType.STATION)) {
                        inGraph.add(point.name);
                    }
                    log.info("KOYA TEST graph nodes={} signals={} stations={}", graph.getNodes().size(),
                        graph.getPoints(com.simibubi.create.content.trains.graph.EdgePointType.SIGNAL).size(), inGraph);
                }
                for (JsonElement e : design.getAsJsonArray("tests")) {
                    JsonObject spec = e.getAsJsonObject();
                    if (!BY_NAME.containsKey(spec.get("at").getAsString())) {
                        continue;
                    }
                    var train = assemble(level, spec);
                    TRAINS.add(train);
                    SPECS.add(spec);
                    STOPS.add(new LinkedHashMap<>());
                    LAST_STATION.add("");
                }
                java.util.Arrays.fill(MIN_VOLT, 1e9);
                startNanos = System.nanoTime();
                stage = 2;
                stageTick = ticks;
                level.getServer().tickRateManager().setTickRate(Integer.getInteger("createtraincontrol.koyaTest.rate", 600));
            }
            case 2 -> {
                if (Boolean.getBoolean("createtraincontrol.koyaTest.parked")) {
                    // showcase copy: trains stand at their platforms with paused schedules; save and quit
                    TRAINS.forEach(t -> t.runtime.paused = true);
                    level.getServer().tickRateManager().setTickRate(20);
                    if (ticks - stageTick > 200) {
                        Create.RAILWAYS.markTracksDirty();
                        for (long packed : CHUNKS) {
                            level.setChunkForced(ChunkPos.getX(packed), ChunkPos.getZ(packed), false);
                        }
                        level.getServer().saveEverything(false, true, true);
                        log.info("KOYA TEST PARKED {} trains saved", TRAINS.size());
                        level.getServer().halt(false);
                        stage = 9;
                    }
                } else {
                    observe(level);
                }
            }
            default -> { }
        }
    }

    /** After a stop the whole train, both ends, must lie on the 30-block platform of its track. */
    private static void checkFit(Train train, String name) {
        JsonObject json = STATION_JSON.get(name);
        if (json == null) {
            return;
        }
        boolean z = "z".equals(json.get("axis").getAsString());
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (var carriage : train.carriages) {
            for (var point : new com.simibubi.create.content.trains.entity.TravellingPoint[] {carriage.getLeadingPoint(), carriage.getTrailingPoint()}) {
                var p = point.getPosition(train.graph);
                double c = z ? p.z : p.x;
                lo = Math.min(lo, c - .5);
                hi = Math.max(hi, c + .5);
            }
        }
        double platformLo = json.getAsJsonArray("platform").get(0).getAsDouble(), platformHi = json.getAsJsonArray("platform").get(1).getAsDouble() + 1;
        FIT.put(train.name.getString() + " @ " + name, new double[] {lo - platformLo, platformHi - hi});
        if (lo < platformLo - .75 || hi > platformHi + .75) {
            FIT_ERRORS.add(String.format(java.util.Locale.ROOT, "%s at %s: train spans %.1f..%.1f, platform %.0f..%.0f", train.name.getString(), name, lo, hi, platformLo, platformHi));
        }
    }

    private static void observe(ServerLevel level) {
        var log = LogUtils.getLogger();
        long gameTicks = ticks - stageTick;
        boolean allDone = !TRAINS.isEmpty();
        int target = Integer.getInteger("createtraincontrol.koyaTest.laps", 1);
        for (int n = 0; n < TRAINS.size(); n++) {
            Train train = TRAINS.get(n);
            var state = TrainTraction.state(train);
            var station = train.getCurrentStation();
            String name = station == null ? "" : station.name;
            if (!name.isEmpty() && !name.equals(LAST_STATION.get(n))) {
                STOPS.get(n).merge(name, 1, Integer::sum);
                checkFit(train, name);
                log.info("KOYA TEST {} arrives {} (tick {}, voltage {} V)", SPECS.get(n).get("name").getAsString(), name, gameTicks, state == null ? -1 : Math.round(state.voltage));
            }
            LAST_STATION.set(n, name);
            if (state != null && Math.abs(train.speed) > .02) {
                MIN_VOLT[n] = Math.min(MIN_VOLT[n], state.voltage);
            }
            MAX_SPEED[n] = Math.max(MAX_SPEED[n], Math.abs(train.speed) * 72);
            if (Math.abs(train.speed) < 1e-3 && name.isEmpty() && !train.runtime.paused) {
                STILL[n]++;
                LONGEST_STILL[n] = Math.max(LONGEST_STILL[n], STILL[n]);
            } else {
                STILL[n] = 0;
            }
            int laps = Integer.MAX_VALUE;
            var loop = SPECS.get(n).getAsJsonArray("loop");
            for (JsonElement e : loop) {
                laps = Math.min(laps, STOPS.get(n).getOrDefault(e.getAsString(), 0));
            }
            allDone &= laps >= target;
            if (gameTicks % 1000 == 0) {
                log.info("KOYA TEST {}: station={} speed={} km/h volts={} dest={} stopsSoFar={} longestStill={}t", SPECS.get(n).get("name").getAsString(),
                    name.isEmpty() ? "-" : name, Math.round(Math.abs(train.speed) * 72), state == null ? -1 : Math.round(state.voltage),
                    train.navigation.destination == null ? "-" : train.navigation.destination.name, STOPS.get(n).size(), LONGEST_STILL[n]);
            }
        }
        worstMspt = Math.max(worstMspt, level.getServer().getAverageTickTimeNanos() / 1e6);
        long limit = Long.getLong("createtraincontrol.koyaTest.maxTicks", 200_000L);
        if (allDone || gameTicks > limit) {
            List<String> failures = new ArrayList<>();
            if (!allDone) { failures.add("timeout after " + gameTicks + " ticks"); }
            if (Create.RAILWAYS.trackNetworks.size() != 1) { failures.add("track graphs: " + Create.RAILWAYS.trackNetworks.size()); }
            failures.addAll(FIT_ERRORS);
            JsonObject report = new JsonObject();
            report.addProperty("ticks", gameTicks);
            report.addProperty("wallSeconds", (System.nanoTime() - startNanos) / 1e9);
            report.addProperty("worstAverageMspt", worstMspt);
            JsonArray trains = new JsonArray();
            for (int n = 0; n < TRAINS.size(); n++) {
                log.info("KOYA TEST RESULT {}: stops={} minVoltage={} V maxSpeed={} km/h longestStandstill={} ticks", SPECS.get(n).get("name").getAsString(),
                    STOPS.get(n), Math.round(MIN_VOLT[n]), Math.round(MAX_SPEED[n]), LONGEST_STILL[n]);
                if (MIN_VOLT[n] < 8500) { failures.add(SPECS.get(n).get("name").getAsString() + " minimum voltage " + Math.round(MIN_VOLT[n]) + " V"); }
                if (LONGEST_STILL[n] > 6000) { failures.add(SPECS.get(n).get("name").getAsString() + " stood still " + LONGEST_STILL[n] + " ticks away from a station"); }
                JsonObject t = new JsonObject();
                t.addProperty("name", SPECS.get(n).get("name").getAsString());
                t.addProperty("distinctStops", STOPS.get(n).size());
                t.addProperty("totalStops", STOPS.get(n).values().stream().mapToInt(Integer::intValue).sum());
                t.addProperty("minVoltageWhileMoving", MIN_VOLT[n]);
                t.addProperty("maxSpeedKmh", MAX_SPEED[n]);
                t.addProperty("longestStandstillTicks", LONGEST_STILL[n]);
                trains.add(t);
            }
            report.add("trains", trains);
            JsonObject fit = new JsonObject();
            double margin = Double.MAX_VALUE;
            for (var entry : FIT.entrySet()) {
                margin = Math.min(margin, Math.min(entry.getValue()[0], entry.getValue()[1]));
            }
            fit.addProperty("stopsChecked", FIT.size());
            fit.addProperty("smallestMarginBlocks", FIT.isEmpty() ? 0 : margin);
            report.add("platformFit", fit);
            JsonArray failed = new JsonArray();
            failures.forEach(failed::add);
            report.add("failures", failed);
            try {
                Files.writeString(Path.of(System.getProperty("createtraincontrol.koyaReport", "koya-test-report.json")), report.toString(), StandardCharsets.UTF_8);
            } catch (java.io.IOException e) {
                log.warn("Could not write the report", e);
            }
            log.info("KOYA TEST {} after {} ticks ({} s wall, worst average tick {} ms): {}", failures.isEmpty() ? "PASSED" : "FAILED", gameTicks,
                Math.round((System.nanoTime() - startNanos) / 1e9), Math.round(worstMspt), failures);
            level.getServer().halt(false);
            stage = 9;
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // train assembly
    // ---------------------------------------------------------------------------------------------------------

    private static Block cee(String id) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("electroenergetics", id));
    }

    private static void underfloor(ServerLevel level, BlockPos pos, Block block) {
        level.setBlock(pos, block.defaultBlockState(), 3);
        var equipment = (UnderfloorBlockEntity) level.getBlockEntity(pos);
        equipment.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
        equipment.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
    }

    private static String reflect(Object target, String field) {
        try {
            var f = StationBlockEntity.class.getDeclaredField(field);
            f.setAccessible(true);
            Object value = f.get(target);
            if (value instanceof com.simibubi.create.content.contraptions.AssemblyException exception) {
                return exception.component.getString();
            }
            return String.valueOf(value);
        } catch (ReflectiveOperationException e) {
            return "?" + e;
        }
    }

    private static Train assemble(ServerLevel level, JsonObject spec) {
        var log = LogUtils.getLogger();
        String at = spec.get("at").getAsString();
        StationBlockEntity station = BY_NAME.get(at);
        JsonObject json = STATION_JSON.get(at);
        BlockPos track = new BlockPos(json.get("tx").getAsInt(), json.get("ty").getAsInt(), json.get("tz").getAsInt());
        Direction along = station.getAssemblyDirection();
        Direction side = along.getClockWise();
        int y = track.getY() + 1;
        log.info("KOYA TEST assembling {} at {} (extends {})", spec.get("name").getAsString(), at, along);
        int total = CARS * (CAR_LENGTH + 1);
        for (int car = 0; car < CARS; car++) {
            int c0 = 1 + car * (CAR_LENGTH + GAP);
            BlockPos origin = track.relative(along, c0 - 1);
            for (int a = 0; a < CAR_LENGTH; a++) {
                for (int l = -1; l <= 1; l++) {
                    level.setBlock(track.relative(along, c0 + a).relative(side, l).atY(y), Blocks.OAK_PLANKS.defaultBlockState(), 3);
                }
            }
            for (int a : new int[] {0, CAR_LENGTH - 1}) {
                level.setBlock(track.relative(along, c0 + a).atY(y), AllBlocks.SMALL_BOGEY.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_AXIS, along.getAxis()), 3);
            }
            underfloor(level, track.relative(along, c0 + 3).atY(y), CTBlocks.UNDERFLOOR_IGBT.get());
            for (int a : new int[] {5, 6}) {
                level.setBlock(track.relative(along, c0 + a).atY(y), cee("red_electric_motor").defaultBlockState(), 3);
            }
            for (int up = 1; up < 5; up++) {
                level.setBlock(track.relative(along, c0 + 5).atY(y + up), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            }
            level.setBlock(track.relative(along, c0 + 5).atY(y + 5), cee("pantograph").defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, along), 3);
            for (int a : new int[] {3, 4, 7, 8}) {
                var pos = track.relative(along, c0 + a).relative(side, 1).atY(y);
                level.setBlock(pos, CTBlocks.UNDERFLOOR_BATTERY.get().defaultBlockState(), 3);
                var battery = (UnderfloorBlockEntity) level.getBlockEntity(pos);
                battery.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
                battery.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
                battery.restoreBattery(.75);
            }
        }
        var conductor = AllBlocks.BLAZE_BURNER.getDefaultState().setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SMOULDERING);
        int rear = 1 + (CARS - 1) * (CAR_LENGTH + GAP) + CAR_LENGTH - 1;  // the rear bogey of the last car
        level.setBlock(track.relative(along, 2).atY(y + 1), conductor, 3);
        level.setBlock(track.relative(along, 1).atY(y + 1), AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING, along), 3);
        level.setBlock(track.relative(along, rear - 1).atY(y + 1), conductor, 3);
        level.setBlock(track.relative(along, rear).atY(y + 1), AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING, along.getOpposite()), 3);
        List<SuperGlueEntity> glues = new ArrayList<>();
        for (int car = 0; car < CARS; car++) {
            int c0 = 1 + car * (CAR_LENGTH + GAP);
            var first = track.relative(along, c0).relative(side, -1).atY(y);
            var last = track.relative(along, c0 + CAR_LENGTH - 1).relative(side, 1).atY(y + 5);
            var glue = new SuperGlueEntity(level, SuperGlueEntity.span(first, last));
            level.addFreshEntity(glue);
            glues.add(glue);
        }
        boolean entered = station.enterAssemblyMode(null);
        station.assemble(null);
        String why = reflect(station, "lastException") + " / failedCarriage=" + reflect(station, "failedCarriageIndex") + " / length=" + reflect(station, "assemblyLength")
            + " / direction=" + reflect(station, "assemblyDirection") + " / entered=" + entered;
        station.exitAssemblyMode();
        var train = station.getStation().getPresentTrain();
        if (train == null) {
            throw new IllegalStateException("Station failed to assemble " + at + ": " + why);
        }
        train.name = Component.literal(spec.get("name").getAsString());
        log.info("KOYA TEST {} assembled: {} carriages", spec.get("name").getAsString(), train.carriages.size());
        List<ScheduleEntry> entries = new ArrayList<>();
        for (JsonElement e : spec.getAsJsonArray("loop")) {
            var instruction = new DestinationInstruction();
            instruction.getData().putString("Text", e.getAsString());
            var delay = new ScheduledDelay();
            delay.getData().putInt("Value", 5);
            entries.add(new ScheduleEntry(instruction, List.of(List.of(delay))));
        }
        train.runtime.setSchedule(new Schedule(entries, true, 0), false);
        train.runtime.paused = false;
        glues.forEach(SuperGlueEntity::discard);
        return train;
    }
}
