package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.registry.CTBlocks;

import net.createfrontier.computer.ControlComputerEntity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.signal.SignalBlockEntity;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;

import de.mrjulsen.crn.data.schedule.instruction.TravelSectionInstruction;
import de.mrjulsen.crn.data.settings.GlobalSettings;
import net.createfrontier.block.RackStructure;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createfrontier.displayboard.BoardStructure;
import net.createfrontier.displayboard.ComputerApp;
import net.createfrontier.displayboard.DisplayBoardBlock;
import net.createfrontier.displayboard.DisplayBoardBlockEntity;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * Opt-in builder of the distributable dispatch test world ({@code -PdispatchTestWorld}, from the client in a fresh flat
 * creative world). A double-track main line of ten stations with passing tracks at two of them and a single-track
 * eastern end with one passing station, and a single-track branch with one passing station, both registered as CFS
 * physical routes with local and rapid services. Two control rooms show each route's line monitor and control panel.
 * Never runs in ordinary saves.
 */
public final class DispatchTestWorld {
    public static final String VERSION = "0.22.36";
    public static final String WORLD = "cfs-dispatch-test-" + VERSION;
    private static final int Y = -60;
    /** Main line: eastbound (outbound) on z=0, westbound on z=6, passing tracks on z=-6 and z=12, single track on z=3. */
    private static final int UP = 0, DOWN = 6, UP_LOOP = -6, DOWN_LOOP = 12, SINGLE = 3;
    /** Branch: eastbound on z=40, westbound passing track on z=46. */
    private static final int BRANCH = 40, BRANCH_LOOP = 46;
    private static final long VERIFY_TICKS = Long.getLong("createtraincontrol.dispatchTestWorld.ticks", 36_000);

    private record Stop(String key, String name, int x, int z, boolean westbound) { }
    private record Room(BlockPos rack, BlockPos monitor, int monitorWidth, int monitorHeight, BlockPos control, int controlWidth,
                        int controlHeight, String route) { }

    private static final List<Stop> STOPS = List.of(
        new Stop("kyujo_d", "球場前", 0, DOWN, true),
        new Stop("shindera_u", "新寺", 110, UP, false), new Stop("shindera_d", "新寺", 110, DOWN, true),
        new Stop("sendai_u", "仙台", 220, UP, false), new Stop("sendai_d", "仙台", 220, DOWN, true),
        new Stop("ichiban_u", "一番町", 320, UP, false), new Stop("ichiban_d", "一番町", 320, DOWN, true),
        new Stop("kokubun_u", "国分町", 400, UP, false), new Stop("kokubun_d", "国分町", 400, DOWN, true),
        new Stop("daigaku_u", "大学前", 520, UP_LOOP, false), new Stop("daigaku_d", "大学前", 520, DOWN_LOOP, true),
        new Stop("fukushi_u", "福祉大前", 720, UP_LOOP, false), new Stop("fukushi_d", "福祉大前", 720, DOWN_LOOP, true),
        new Stop("nakayama_u", "中山", 860, UP, false), new Stop("nakayama_d", "中山", 860, DOWN, true),
        new Stop("mizunomori_u", "水の森公園", 1040, UP, false), new Stop("mizunomori_d", "水の森公園", 1040, DOWN, true),
        new Stop("honsha", "地鉄本社前", 1180, SINGLE, false),
        new Stop("izumi_sendai", "仙台", 196, BRANCH, true),
        new Stop("izumi_u", "いずみ", 400, BRANCH, false), new Stop("izumi_d", "いずみ", 400, BRANCH_LOOP, true),
        new Stop("hiyoridai", "ひより台", 540, BRANCH, false));

    /** Trains: name, pattern, and the eastbound platform each is assembled at. */
    private static final String[][] FLEET = {
        {"801A", "local", "shindera_u"}, {"803A", "rapid", "kokubun_u"}, {"805A", "local", "nakayama_u"}, {"807A", "rapid", "sendai_u"},
        {"901B", "izumi", "izumi_u"}, {"903B", "izumi", "hiyoridai"}};

    private static final Map<String, StationBlockEntity> STATIONS = new LinkedHashMap<>();
    private static final List<Train> TRAINS = new ArrayList<>();
    private static final List<Room> ROOMS = List.of(
        new Room(new BlockPos(190, Y, -40), new BlockPos(198, Y, -52), 14, 4, new BlockPos(214, Y, -52), 10, 4, "main"),
        new Room(new BlockPos(236, Y, -40), new BlockPos(244, Y, -52), 10, 3, new BlockPos(256, Y, -52), 8, 3, "izumi"));
    private static final Map<UUID, List<String>> VISITS = new HashMap<>();
    private static final Map<UUID, String> AT = new HashMap<>();
    private static final Map<UUID, Long> STILL = new HashMap<>();
    private static final Map<UUID, Double> MR = new HashMap<>();
    private static int ticks;
    private static long started;
    private static boolean built, assembled, scheduled, configured, reported;
    private static volatile boolean done;

    private DispatchTestWorld() { }

    public static boolean enabled() {
        return Boolean.getBoolean("createtraincontrol.dispatchTestWorld");
    }

    /**
     * {@code -PdispatchTestWorld.headless}: runs on a dedicated server with no player (the racks are placed by a fake player), and
     * stops the server when the verification ends.
     */
    static boolean headless() {
        return Boolean.getBoolean("createtraincontrol.dispatchTestWorld.headless");
    }

    /** True once the world is built, verified and saved; the client then closes the game. */
    public static boolean done() {
        return done;
    }

    public static void tick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        if (done || !headless() && event.getServer().getPlayerList().getPlayers().isEmpty()) {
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
            STATIONS.forEach((key, station) -> station.updateName(stop(key).name()));
            for (var train : FLEET) {
                assemble(level, train[0], STATIONS.get(train[2]));
            }
            assembled = true;
            return;
        }
        if (assembled && !scheduled && ticks >= 220) {
            configure(level);
            schedule(level);
            scheduled = true;
            started = level.getGameTime();
            command(level, "tick rate " + Integer.getInteger("createtraincontrol.dispatchTestWorld.rate", 400));
            return;
        }
        if (!scheduled) {
            return;
        }
        if (level.getGameTime() % 20 == 0) {
            cool(level);
        }
        if (!configured) {
            configured = rooms(level);
            return;
        }
        observe(level);
        if (level.getGameTime() - started >= VERIFY_TICKS && !reported) {
            reported = true;
            verify(level);
            if (headless()) {
                done = true;
                LogUtils.getLogger().info("DISPATCH TEST WORLD DONE");
                level.getServer().halt(false);
                return;
            }
            command(level, "tick rate 20");
            level.getServer().saveEverything(true, true, true);
            done = true;
        }
    }

    private static Stop stop(String key) {
        return STOPS.stream().filter(stop -> stop.key().equals(key)).findFirst().orElseThrow();
    }

    // ---- track ----

    private static void build(ServerLevel level) {
        for (String text : List.of("gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false",
                "weather clear", "time set noon", "setworldspawn 210 -59 -44")) {
            command(level, text);
        }
        // Straight track first: the curves below turn their end blocks into junctions.
        straight(level, -20, DOWN, 900, DOWN);
        straight(level, 60, UP, 900, UP);
        for (int x0 : new int[] {470, 670}) {
            straight(level, x0, UP_LOOP, x0 + 100, UP_LOOP);
            straight(level, x0, DOWN_LOOP, x0 + 100, DOWN_LOOP);
        }
        straight(level, 932, SINGLE, 990, SINGLE);
        straight(level, 1022, UP, 1070, UP);
        straight(level, 1022, DOWN, 1070, DOWN);
        straight(level, 1102, SINGLE, 1200, SINGLE);
        straight(level, 170, BRANCH, 560, BRANCH);
        straight(level, 367, BRANCH_LOOP, 433, BRANCH_LOOP);
        // West terminus crossover: trains reverse at 球場前 on the westbound track and cross to the eastbound one.
        curve(level, 40, DOWN, 72, UP);
        // Passing tracks at 大学前 and 福祉大前 for both directions.
        for (int x0 : new int[] {438, 638}) {
            curve(level, x0, UP, x0 + 32, UP_LOOP);
            curve(level, x0 + 132, UP_LOOP, x0 + 164, UP);
            curve(level, x0, DOWN, x0 + 32, DOWN_LOOP);
            curve(level, x0 + 132, DOWN_LOOP, x0 + 164, DOWN);
        }
        // Double track merges into single track beyond 中山, opens out at 水の森公園 and closes again to 地鉄本社前.
        curve(level, 900, UP, 932, SINGLE);
        curve(level, 900, DOWN, 932, SINGLE);
        curve(level, 990, SINGLE, 1022, UP);
        curve(level, 990, SINGLE, 1022, DOWN);
        curve(level, 1070, UP, 1102, SINGLE);
        curve(level, 1070, DOWN, 1102, SINGLE);
        curve(level, 335, BRANCH, 367, BRANCH_LOOP);
        curve(level, 433, BRANCH_LOOP, 465, BRANCH);
        for (var stop : STOPS) {
            STATIONS.put(stop.key(), station(level, stop.x(), stop.z(), stop.westbound()));
        }
        // Block signals: eastbound signals stand on the north side of their track, westbound ones on the south side.
        for (int x : new int[] {90, 175, 270, 360, 425, 565, 625, 765, 880}) {
            signal(level, x, UP, false);
        }
        for (int x : new int[] {565, 765}) {
            signal(level, x, UP_LOOP, false);
        }
        for (int x : new int[] {890, 812, 675, 612, 475, 385, 300, 200, 95}) {
            signal(level, x, DOWN, true);
        }
        for (int x : new int[] {675, 475}) {
            signal(level, x, DOWN_LOOP, true);
        }
        // The passing track and the through track of a passing station must be separate blocks (docs/railway-line-control.md),
        // so each has its own signal right after the switch where it leaves the other: a train waiting on the passing track
        // does not close the through track to a train that passes.
        for (int x : new int[] {475, 675}) {
            signal(level, x, UP, false);
            signal(level, x, UP_LOOP, false);
        }
        for (int x : new int[] {565, 765}) {
            signal(level, x, DOWN, true);
            signal(level, x, DOWN_LOOP, true);
        }
        // Single track: one block from 中山 to the passing tracks at 水の森公園, one from there to the terminus.
        signal(level, 940, SINGLE, false);
        signal(level, 940, SINGLE, true);
        signal(level, 1028, UP, false);
        signal(level, 1028, DOWN, true);
        signal(level, 1064, UP, false);
        signal(level, 1064, DOWN, true);
        signal(level, 210, BRANCH, false);
        signal(level, 210, BRANCH, true);
        signal(level, 372, BRANCH, false);
        signal(level, 372, BRANCH_LOOP, true);
        signal(level, 428, BRANCH, false);
        signal(level, 428, BRANCH_LOOP, true);
        // Each platform's name board stands beside its station block, clear of both tracks.
        for (var stop : STOPS) {
            var block = STATIONS.get(stop.key()).getBlockPos();
            sign(level, stop.westbound() ? block.west() : block.east(), stop.name(), stop.westbound() ? "← 下り" : "上り →", "", "");
        }
        command(level, "tp @a 210 -59 -44 180 10");
        for (String item : List.of("create:wrench", "create:goggles", "create:schedule", "create:track_signal", "create:track_station")) {
            command(level, "give @a " + item);
        }
        LogUtils.getLogger().info("DISPATCH TEST WORLD built {} stations", STATIONS.size());
    }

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

    private static void straight(ServerLevel level, int x1, int z, int x2, int z2) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++) {
            var pos = new BlockPos(x, Y, z);
            bed(level, pos);
            level.setBlock(pos, AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO), 3);
        }
    }

    /** An S-shaped turnout from {@code (x1, z1)} eastwards to {@code (x2, z2)}, both on straight east–west track. */
    private static void curve(ServerLevel level, int x1, int z1, int x2, int z2) {
        BlockPos first = new BlockPos(x1, Y, z1), second = new BlockPos(x2, Y, z2);
        for (var pos : List.of(first, second)) {
            bed(level, pos);
            var state = level.getBlockState(pos);
            if (!state.is(AllBlocks.TRACK.get()) || !state.getValue(TrackBlock.HAS_BE)) {
                level.setBlock(pos, AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO).setValue(TrackBlock.HAS_BE, true), 3);
            }
        }
        var track = (TrackBlock) AllBlocks.TRACK.get();
        Vec3 east = Vec3.atLowerCornerOf(Direction.EAST.getNormal()), west = Vec3.atLowerCornerOf(Direction.WEST.getNormal());
        var connection = new BezierConnection(Couple.create(first, second),
            Couple.create(track.getCurveStart(level, first, level.getBlockState(first), east),
                track.getCurveStart(level, second, level.getBlockState(second), west)),
            Couple.create(east, west), Couple.create(new Vec3(0, 1, 0), new Vec3(0, 1, 0)), true, false, TrackMaterial.ANDESITE);
        int count = (int) Math.ceil(connection.getLength() * 2);
        for (int n = 0; n <= count; n++) {
            bed(level, BlockPos.containing(connection.getPosition((double) n / count)));
        }
        ((TrackBlockEntity) level.getBlockEntity(first)).addConnection(connection);
        ((TrackBlockEntity) level.getBlockEntity(second)).addConnection(connection.secondary());
    }

    /** A station on east–west track; a westbound one stands south of the track, an eastbound one north of it. */
    private static StationBlockEntity station(ServerLevel level, int x, int z, boolean westbound) {
        BlockPos target = new BlockPos(x, Y, z), pos = target.offset(0, 0, westbound ? -4 : 4);
        level.setBlock(pos.below(), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
        level.setBlock(pos, AllBlocks.TRACK_STATION.getDefaultState(), 3);
        var station = (StationBlockEntity) level.getBlockEntity(pos);
        var tag = new CompoundTag();
        tag.put("TargetTrack", NbtUtils.writeBlockPos(target.subtract(pos)));
        tag.putBoolean("TargetDirection", westbound);
        tag.putBoolean("Ortho", true);
        station.edgePoint.read(tag, level.registryAccess(), false);
        station.setChanged();
        return station;
    }

    private static void signal(ServerLevel level, int x, int z, boolean westbound) {
        BlockPos target = new BlockPos(x, Y, z), pos = target.offset(0, 0, westbound ? -2 : 2);
        level.setBlock(pos.below(), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
        level.setBlock(pos, AllBlocks.TRACK_SIGNAL.getDefaultState(), 3);
        var signal = (SignalBlockEntity) level.getBlockEntity(pos);
        var tag = new CompoundTag();
        tag.put("TargetTrack", NbtUtils.writeBlockPos(target.subtract(pos)));
        tag.putBoolean("TargetDirection", westbound);
        tag.putBoolean("Ortho", true);
        signal.edgePoint.read(tag, level.registryAccess(), false);
        signal.setChanged();
    }

    private static void sign(ServerLevel level, BlockPos pos, String... lines) {
        level.setBlock(pos.below(), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
        level.setBlock(pos, Blocks.OAK_SIGN.defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign) {
            var text = sign.getFrontText();
            for (int i = 0; i < lines.length && i < 4; i++) {
                text = text.setMessage(i, Component.literal(lines[i]));
            }
            sign.setText(text, true);
            sign.setChanged();
        }
    }

    // ---- trains ----

    /** A one-car double-ended diesel train built on the station's assembly side, which is the side trains arrive from. */
    private static void assemble(ServerLevel level, String name, StationBlockEntity station) {
        BlockPos at = station.getBlockPos();
        var direction = station.getAssemblyDirection();
        if (direction.getAxis() != Direction.Axis.X) {
            throw new IllegalStateException("Unexpected assembly direction " + direction + " at " + at);
        }
        int step = direction.getStepX(), x0 = at.getX();
        int z = stop(STATIONS.entrySet().stream().filter(entry -> entry.getValue() == station).findFirst().orElseThrow().getKey()).z();
        for (int x = 1; x <= 7; x++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlock(new BlockPos(x0 + step * x, Y + 1, z + dz), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            }
        }
        for (int x : new int[] {1, 7}) {
            level.setBlock(new BlockPos(x0 + step * x, Y + 1, z), AllBlocks.SMALL_BOGEY.getDefaultState()
                .setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.X), 3);
        }
        underfloor(level, new BlockPos(x0 + step * 3, Y + 1, z), CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        // Without a compressor the main reservoir only empties and, below 640 kPa, the drive cuts out for good (docs/train-air-brake.md).
        underfloor(level, new BlockPos(x0 + step * 2, Y + 1, z), CTBlocks.UNDERFLOOR_COMPRESSOR.get().defaultBlockState());
        var diesel = BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel"));
        for (int x : new int[] {4, 5}) {
            var tank = underfloor(level, new BlockPos(x0 + step * x, Y + 1, z), CTBlocks.UNDERFLOOR_TANK.get().defaultBlockState());
            tank.tank().fill(new FluidStack(diesel, 16_000), IFluidHandler.FluidAction.EXECUTE);
        }
        var conductor = AllBlocks.BLAZE_BURNER.getDefaultState().setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SMOULDERING);
        level.setBlock(new BlockPos(x0 + step * 2, Y + 2, z), conductor, 3);
        level.setBlock(new BlockPos(x0 + step, Y + 2, z), AllBlocks.TRAIN_CONTROLS.getDefaultState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, direction), 3);
        level.setBlock(new BlockPos(x0 + step * 6, Y + 2, z), conductor, 3);
        level.setBlock(new BlockPos(x0 + step * 7, Y + 2, z), AllBlocks.TRAIN_CONTROLS.getDefaultState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, direction.getOpposite()), 3);
        var glue = new SuperGlueEntity(level, SuperGlueEntity.span(new BlockPos(x0 + step, Y + 1, z - 1), new BlockPos(x0 + step * 7, Y + 2, z + 1)));
        level.addFreshEntity(glue);
        station.enterAssemblyMode(null);
        station.assemble(null);
        station.exitAssemblyMode();
        var train = station.getStation().getPresentTrain();
        if (train == null) {
            throw new IllegalStateException("Test train " + name + " did not assemble");
        }
        train.name = Component.literal(name);
        glue.discard();
        TRAINS.add(train);
    }

    private static UnderfloorBlockEntity underfloor(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        level.setBlock(pos, state, 3);
        var equipment = (UnderfloorBlockEntity) level.getBlockEntity(pos);
        equipment.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
        equipment.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
        return equipment;
    }

    // ---- configuration ----

    private static String id(String key) {
        return STATIONS.get(key).getStation().id.toString();
    }

    private static JsonArray anchor(int x, int z, String facing) {
        var anchor = new JsonArray();
        anchor.add(x);
        anchor.add(Y);
        anchor.add(z);
        anchor.add(facing);
        return anchor;
    }

    private static void section(JsonObject sections, String key, String name, String route, String role, int[]... points) {
        var section = new JsonObject();
        section.addProperty("name", name);
        section.addProperty("route", route);
        if (!role.equals("main")) {
            section.addProperty("role", role);
        }
        var anchors = new JsonArray();
        String facing = points[points.length - 1][0] > points[0][0] ? "east" : "west";
        for (int[] point : points) {
            anchors.add(anchor(point[0], point[1], facing));
        }
        section.add("anchors", anchors);
        sections.add(key, section);
    }

    private static JsonObject call(String station, String route, boolean turnback, String... sections) {
        var call = new JsonObject();
        call.addProperty("station", id(station));
        call.addProperty("route", route);
        var list = new JsonArray();
        for (String section : sections) {
            list.add(section);
        }
        call.add("sections", list);
        if (turnback) {
            call.addProperty("turnback", true);
        }
        return call;
    }

    private static JsonObject pattern(String name, String service, String destination, JsonObject... calls) {
        var pattern = new JsonObject();
        pattern.addProperty("name", name);
        pattern.addProperty("service", service);
        pattern.addProperty("destination", id(destination));
        var list = new JsonArray();
        for (var call : calls) {
            list.add(call);
        }
        pattern.add("calls", list);
        return pattern;
    }

    /** The whole route as CFS sections and stopping patterns; anchors sit on straight track between switches. */
    static String config() {
        var root = new JsonObject();
        var routes = new JsonObject();
        var main = new JsonObject();
        main.addProperty("name", "本線");
        main.addProperty("color", "#2f9e55");
        routes.add("main", main);
        var izumi = new JsonObject();
        izumi.addProperty("name", "いずみ線");
        izumi.addProperty("color", "#e07b24");
        routes.add("izumi", izumi);
        root.add("routes", routes);
        var services = new JsonObject();
        var local = new JsonObject();
        local.addProperty("name", "普通");
        local.addProperty("shortName", "普");
        local.addProperty("color", "#3a9a4c");
        local.addProperty("dwell", 15);
        services.add("local", local);
        var rapid = new JsonObject();
        rapid.addProperty("name", "快速");
        rapid.addProperty("shortName", "快");
        rapid.addProperty("color", "#e04a8a");
        rapid.addProperty("dwell", 15);
        services.add("rapid", rapid);
        root.add("services", services);

        var s = new JsonObject();
        // Eastbound main line.
        section(s, "xo", "球場前 折返し", "main", "main", new int[] {20, DOWN}, new int[] {80, UP});
        section(s, "u01", "球場前→新寺", "main", "main", new int[] {80, UP}, new int[] {116, UP});
        section(s, "u12", "新寺→仙台", "main", "main", new int[] {116, UP}, new int[] {226, UP});
        section(s, "u23", "仙台→一番町", "main", "main", new int[] {226, UP}, new int[] {326, UP});
        section(s, "u34", "一番町→国分町", "main", "main", new int[] {326, UP}, new int[] {406, UP});
        section(s, "u4a", "国分町 出発", "main", "main", new int[] {406, UP}, new int[] {430, UP});
        section(s, "dg_in_u", "大学前 待避線へ", "main", "main", new int[] {430, UP}, new int[] {500, UP_LOOP});
        section(s, "dg_loop_u", "大学前 上り待避線", "main", "refuge", new int[] {500, UP_LOOP}, new int[] {540, UP_LOOP});
        section(s, "dg_out_u", "大学前 待避線から", "main", "main", new int[] {540, UP_LOOP}, new int[] {610, UP});
        section(s, "dg_main_u", "大学前 上り通過線", "main", "through", new int[] {430, UP}, new int[] {520, UP}, new int[] {610, UP});
        section(s, "dg_exit_u", "大学前 出口", "main", "main", new int[] {610, UP}, new int[] {626, UP});
        section(s, "fd_in_u", "福祉大前 待避線へ", "main", "main", new int[] {626, UP}, new int[] {700, UP_LOOP});
        section(s, "fd_loop_u", "福祉大前 上り待避線", "main", "refuge", new int[] {700, UP_LOOP}, new int[] {740, UP_LOOP});
        section(s, "fd_out_u", "福祉大前 待避線から", "main", "main", new int[] {740, UP_LOOP}, new int[] {810, UP});
        section(s, "fd_main_u", "福祉大前 上り通過線", "main", "through", new int[] {626, UP}, new int[] {720, UP}, new int[] {810, UP});
        section(s, "fd_exit_u", "福祉大前 出口", "main", "main", new int[] {810, UP}, new int[] {826, UP});
        section(s, "u5", "福祉大前→中山", "main", "main", new int[] {826, UP}, new int[] {866, UP});
        section(s, "u6", "中山 単線へ", "main", "main", new int[] {866, UP}, new int[] {945, SINGLE});
        section(s, "nm_e", "中山→水の森公園 単線", "main", "main", new int[] {945, SINGLE}, new int[] {985, SINGLE});
        section(s, "mi_u", "水の森公園 上り", "main", "main", new int[] {985, SINGLE}, new int[] {1046, UP});
        section(s, "mo_u", "水の森公園 単線へ", "main", "main", new int[] {1046, UP}, new int[] {1110, SINGLE});
        section(s, "mt_e", "水の森公園→地鉄本社前 単線", "main", "main", new int[] {1110, SINGLE}, new int[] {1186, SINGLE});
        // Westbound main line.
        section(s, "mt_w", "地鉄本社前→水の森公園 単線", "main", "main", new int[] {1186, SINGLE}, new int[] {1110, SINGLE});
        section(s, "mi_d", "水の森公園 下り", "main", "main", new int[] {1110, SINGLE}, new int[] {1034, DOWN});
        section(s, "mo_d", "水の森公園 単線へ（下り）", "main", "main", new int[] {1034, DOWN}, new int[] {985, SINGLE});
        section(s, "nm_w", "水の森公園→中山 単線", "main", "main", new int[] {985, SINGLE}, new int[] {945, SINGLE});
        section(s, "d6", "中山 複線へ", "main", "main", new int[] {945, SINGLE}, new int[] {854, DOWN});
        section(s, "d5", "中山 出発", "main", "main", new int[] {854, DOWN}, new int[] {814, DOWN});
        section(s, "fd_in_d", "福祉大前 待避線へ（下り）", "main", "main", new int[] {814, DOWN}, new int[] {740, DOWN_LOOP});
        section(s, "fd_loop_d", "福祉大前 下り待避線", "main", "refuge", new int[] {740, DOWN_LOOP}, new int[] {700, DOWN_LOOP});
        section(s, "fd_out_d", "福祉大前 待避線から（下り）", "main", "main", new int[] {700, DOWN_LOOP}, new int[] {630, DOWN});
        section(s, "fd_main_d", "福祉大前 下り通過線", "main", "through", new int[] {814, DOWN}, new int[] {720, DOWN}, new int[] {630, DOWN});
        section(s, "fd_exit_d", "福祉大前 出口（下り）", "main", "main", new int[] {630, DOWN}, new int[] {614, DOWN});
        section(s, "dg_in_d", "大学前 待避線へ（下り）", "main", "main", new int[] {614, DOWN}, new int[] {540, DOWN_LOOP});
        section(s, "dg_loop_d", "大学前 下り待避線", "main", "refuge", new int[] {540, DOWN_LOOP}, new int[] {500, DOWN_LOOP});
        section(s, "dg_out_d", "大学前 待避線から（下り）", "main", "main", new int[] {500, DOWN_LOOP}, new int[] {430, DOWN});
        section(s, "dg_main_d", "大学前 下り通過線", "main", "through", new int[] {614, DOWN}, new int[] {520, DOWN}, new int[] {430, DOWN});
        section(s, "dg_exit_d", "大学前 出口（下り）", "main", "main", new int[] {430, DOWN}, new int[] {414, DOWN});
        section(s, "d4", "国分町 到着", "main", "main", new int[] {414, DOWN}, new int[] {394, DOWN});
        section(s, "d3", "国分町→一番町", "main", "main", new int[] {394, DOWN}, new int[] {314, DOWN});
        section(s, "d2", "一番町→仙台", "main", "main", new int[] {314, DOWN}, new int[] {214, DOWN});
        section(s, "d1", "仙台→新寺", "main", "main", new int[] {214, DOWN}, new int[] {104, DOWN});
        section(s, "d0", "新寺→球場前", "main", "main", new int[] {104, DOWN}, new int[] {-6, DOWN});
        // Branch.
        section(s, "si_e", "仙台→いずみ 単線", "izumi", "main", new int[] {215, BRANCH}, new int[] {320, BRANCH});
        section(s, "bi_u", "いずみ 上り", "izumi", "main", new int[] {320, BRANCH}, new int[] {406, BRANCH});
        section(s, "bo_u", "いずみ 単線へ", "izumi", "main", new int[] {406, BRANCH}, new int[] {470, BRANCH});
        section(s, "hy_e", "いずみ→ひより台 単線", "izumi", "main", new int[] {470, BRANCH}, new int[] {546, BRANCH});
        section(s, "hy_w", "ひより台→いずみ 単線", "izumi", "main", new int[] {546, BRANCH}, new int[] {470, BRANCH});
        section(s, "bi_d", "いずみ 下り", "izumi", "main", new int[] {470, BRANCH}, new int[] {394, BRANCH_LOOP});
        section(s, "bo_d", "いずみ 単線へ（下り）", "izumi", "main", new int[] {394, BRANCH_LOOP}, new int[] {320, BRANCH});
        section(s, "si_w", "いずみ→仙台 単線", "izumi", "main", new int[] {320, BRANCH}, new int[] {215, BRANCH});
        s.getAsJsonObject("u12").addProperty("period", 600);
        s.getAsJsonObject("u12").addProperty("departures", 4);
        root.add("sections", s);

        var patterns = new JsonObject();
        patterns.add("local", pattern("普通 地鉄本社前・球場前", "local", "honsha",
            call("kyujo_d", "main", true, "xo", "u01"),
            call("shindera_u", "main", false, "u12"),
            call("sendai_u", "main", false, "u23"),
            call("ichiban_u", "main", false, "u34"),
            call("kokubun_u", "main", false, "u4a", "dg_in_u"),
            call("daigaku_u", "main", false, "dg_loop_u", "dg_out_u", "dg_exit_u", "fd_in_u"),
            call("fukushi_u", "main", false, "fd_loop_u", "fd_out_u", "fd_exit_u", "u5"),
            call("nakayama_u", "main", false, "u6", "nm_e", "mi_u"),
            call("mizunomori_u", "main", false, "mo_u", "mt_e"),
            withDestination(call("honsha", "main", true, "mt_w", "mi_d"), "kyujo_d"),
            withDestination(call("mizunomori_d", "main", false, "mo_d", "nm_w", "d6"), "kyujo_d"),
            withDestination(call("nakayama_d", "main", false, "d5", "fd_in_d"), "kyujo_d"),
            withDestination(call("fukushi_d", "main", false, "fd_loop_d", "fd_out_d", "fd_exit_d", "dg_in_d"), "kyujo_d"),
            withDestination(call("daigaku_d", "main", false, "dg_loop_d", "dg_out_d", "dg_exit_d", "d4"), "kyujo_d"),
            withDestination(call("kokubun_d", "main", false, "d3"), "kyujo_d"),
            withDestination(call("ichiban_d", "main", false, "d2"), "kyujo_d"),
            withDestination(call("sendai_d", "main", false, "d1"), "kyujo_d"),
            withDestination(call("shindera_d", "main", false, "d0"), "kyujo_d")));
        patterns.add("rapid", pattern("快速 地鉄本社前・球場前", "rapid", "honsha",
            call("kyujo_d", "main", true, "xo", "u01", "u12"),
            call("sendai_u", "main", false, "u23", "u34"),
            call("kokubun_u", "main", false, "u4a", "dg_main_u", "dg_exit_u", "fd_main_u", "fd_exit_u", "u5"),
            call("nakayama_u", "main", false, "u6", "nm_e", "mi_u"),
            call("mizunomori_u", "main", false, "mo_u", "mt_e"),
            withDestination(call("honsha", "main", true, "mt_w", "mi_d"), "kyujo_d"),
            withDestination(call("mizunomori_d", "main", false, "mo_d", "nm_w", "d6"), "kyujo_d"),
            withDestination(call("nakayama_d", "main", false, "d5", "fd_main_d", "fd_exit_d", "dg_main_d", "dg_exit_d", "d4"), "kyujo_d"),
            withDestination(call("kokubun_d", "main", false, "d3", "d2"), "kyujo_d"),
            withDestination(call("sendai_d", "main", false, "d1", "d0"), "kyujo_d")));
        patterns.add("izumi", pattern("いずみ線 ひより台・仙台", "local", "hiyoridai",
            call("izumi_sendai", "izumi", true, "si_e", "bi_u"),
            call("izumi_u", "izumi", false, "bo_u", "hy_e"),
            withDestination(call("hiyoridai", "izumi", true, "hy_w", "bi_d"), "izumi_sendai"),
            withDestination(call("izumi_d", "izumi", false, "bo_d", "si_w"), "izumi_sendai")));
        root.add("patterns", patterns);

        var refuges = new JsonArray();
        refuges.add(refuge("dg_loop_u", "u4a", "dg_main_u", "dg_exit_u"));
        refuges.add(refuge("fd_loop_u", "dg_exit_u", "fd_main_u", "fd_exit_u"));
        refuges.add(refuge("fd_loop_d", "d5", "fd_main_d", "fd_exit_d"));
        refuges.add(refuge("dg_loop_d", "fd_exit_d", "dg_main_d", "dg_exit_d"));
        root.add("refuges", refuges);
        var single = new JsonObject();
        single.add("nakayama", pair("nm_e", "nm_w"));
        single.add("honsha", pair("mt_e", "mt_w"));
        single.add("izumi_west", pair("si_e", "si_w"));
        single.add("izumi_east", pair("hy_e", "hy_w"));
        root.add("singleTracks", single);
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root);
    }

    private static JsonObject withDestination(JsonObject call, String station) {
        call.addProperty("destination", id(station));
        return call;
    }

    private static JsonObject refuge(String platform, String approach, String through, String exit) {
        var rule = new JsonObject();
        rule.addProperty("local", "local");
        rule.addProperty("express", "rapid");
        rule.addProperty("platform", platform);
        rule.addProperty("approach", approach);
        rule.addProperty("through", through);
        rule.addProperty("exit", exit);
        rule.addProperty("timeout", 90);
        return rule;
    }

    private static JsonObject pair(String forward, String reverse) {
        var pair = new JsonObject();
        pair.addProperty("forward", forward);
        pair.addProperty("reverse", reverse);
        return pair;
    }

    private static void configure(ServerLevel level) {
        String json = config();
        var compiled = RailServiceConfig.read(json);
        compiled.validateDepartureOrders();
        var resolved = RailSectionGraph.resolve(compiled.sections().values());
        var missing = compiled.sections().keySet().stream().filter(key -> !resolved.containsKey(key)).toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Unresolved test sections " + missing);
        }
        var single = SingleTrackDispatch.resolve(compiled, resolved, RailServices.stationIndex());
        if (!single.resolved().containsAll(compiled.singleTracks().keySet())) {
            throw new IllegalStateException("Unresolved single tracks: resolved " + single.resolved());
        }
        var data = RailServiceData.get(level.getServer());
        data.configuration = json;
        data.setDirty();
        try {
            var folder = level.getServer().getWorldPath(LevelResource.ROOT).resolve("serverconfig");
            Files.createDirectories(folder);
            Files.writeString(folder.resolve("cfs-rail-services.json"), json, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        LogUtils.getLogger().info("DISPATCH TEST WORLD configured {} sections, {} patterns, {} single tracks", resolved.size(),
            compiled.patterns().size(), single.resolved().size());
    }

    private static void schedule(ServerLevel level) {
        var settings = GlobalSettings.getInstance();
        var lines = Map.of("main", settings.createOrGetTrainLine("本線").getId(), "izumi", settings.createOrGetTrainLine("いずみ線").getId());
        var config = RailServiceConfig.read(RailServiceData.get(level.getServer()).configuration);
        for (int i = 0; i < TRAINS.size(); i++) {
            var train = TRAINS.get(i);
            var pattern = config.patterns().get(FLEET[i][1]);
            List<ScheduleEntry> entries = new ArrayList<>();
            var section = new TravelSectionInstruction();
            section.getData().putUUID(TravelSectionInstruction.NBT_TRAIN_LINE, lines.get(pattern.calls().getFirst().route()));
            section.getData().putBoolean(TravelSectionInstruction.NBT_USABLE, true);
            entries.add(new ScheduleEntry(section, List.of()));
            var marker = new RailServiceInstruction();
            marker.getData().putString("Text", pattern.key());
            entries.add(new ScheduleEntry(marker, List.of()));
            int start = 0;
            UUID home = STATIONS.get(FLEET[i][2]).getStation().id;
            for (int c = 0; c < pattern.calls().size(); c++) {
                var call = pattern.calls().get(c);
                if (call.station().equals(home)) {
                    start = entries.size();
                }
                var instruction = new DestinationInstruction();
                instruction.getData().putString("Text", STATIONS.values().stream().filter(station -> station.getStation().id.equals(call.station()))
                    .findFirst().orElseThrow().getStation().name);
                var delay = new ScheduledDelay();
                delay.getData().putInt("Value", 5);
                entries.add(new ScheduleEntry(instruction, List.of(List.of(delay))));
            }
            train.runtime.setSchedule(new Schedule(entries, true, start), false);
        }
        LogUtils.getLogger().info("DISPATCH TEST WORLD scheduled {} trains", TRAINS.size());
    }

    // ---- control rooms ----

    /**
     * CFS 1.0.10 racks are water cooled and only water cools them: the test keeps each rack's inlet full of water at 20 °C and empties
     * its warm water outlet, as a pump and a drain would.
     */
    private static void cool(ServerLevel level) {
        for (var room : ROOMS) {
            var terminal = RackStructure.cell(room.rack(), Direction.SOUTH, 0, RackStructure.REAR_TERMINAL);
            if (level.isLoaded(terminal) && level.getBlockEntity(terminal) instanceof ControlComputerEntity computer && computer.isRack()) {
                var cooling = computer.cooling();
                cooling.inlet.fill(new net.neoforged.neoforge.fluids.FluidStack(net.minecraft.world.level.material.Fluids.WATER,
                    net.createfrontier.computer.RackCooling.TANK), net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
                cooling.outlet.drain(net.createfrontier.computer.RackCooling.TANK,
                    net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
            }
        }
    }

    /** Places both control rooms once the services are running; returns false until both computers have their lines. */
    private static boolean rooms(ServerLevel level) {
        var data = DispatchData.get(level.getServer());
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        boolean ready = true;
        for (var room : ROOMS) {
            var terminal = RackStructure.cell(room.rack(), Direction.SOUTH, 0, RackStructure.REAR_TERMINAL);
            if (!(level.getBlockEntity(terminal) instanceof ControlComputerEntity)) {
                if (!RackStructure.placeCabinet(level, room.rack(), Direction.SOUTH, player)) {
                    throw new IllegalStateException("No room for the server rack at " + room.rack());
                }
                // CFS 1.0.8: every cluster carries the CPU design it was made from; the learning design stands in here.
                var chip = net.createfrontier.cpu.CpuChip.of(net.createfrontier.cpu.CpuDesign.tutorial(), false);
                for (int tray = 0; tray < RackStructure.CAPACITY; tray++) {
                    RackStructure.addCluster(level, room.rack(), Direction.SOUTH, player, true, chip);
                }
                // CFS 1.0.12: a rack without a GPU card drives no screens (D35); a card of the learning GPU (four screens) gives the two rooms their screens.
                if (level.getBlockEntity(terminal) instanceof ControlComputerEntity placed) {
                    placed.installGpuCard(net.createfrontier.item.GpuCardItem.learning());
                }
                var monitorFeed = board(level, room.monitor(), room.monitorWidth(), room.monitorHeight());
                var controlFeed = board(level, room.control(), room.controlWidth(), room.controlHeight());
                power(level, terminal, terminal.east(2), 120);
                power(level, monitorFeed, monitorFeed.north(2), 120);
                power(level, controlFeed, controlFeed.north(2), 120);
                register(level, terminal, room.monitor());
                register(level, terminal, room.control());
                sign(level, room.rack().south(3).east(3), room.route().equals("main") ? "本線" : "いずみ線", "運行管理", "在線モニタ（左）", "運行操作盤（右）");
                ready = false;
                continue;
            }
            var line = data.lines.values().stream().filter(saved -> saved.pos.equals(terminal)).findFirst().orElse(null);
            var route = RailServices.routes().stream().filter(candidate -> candidate.name().equals(room.route().equals("main") ? "本線" : "いずみ線"))
                .findFirst().orElse(null);
            var computer = (ControlComputerEntity) level.getBlockEntity(terminal);
            if (computer.gpuCard().isEmpty()) {
                computer.installGpuCard(net.createfrontier.item.GpuCardItem.learning());
            }
            if (!computer.powerRequested()) {
                computer.bootNow();  // CFS 1.0.5 racks never start on their own (D21).
            }
            if (line == null || route == null || !computer.powered()) {
                if (level.getGameTime() % 200 == 0) {
                    LogUtils.getLogger().info("DISPATCH TEST WORLD waiting for room {}: line={}, routes={}, rack={}, powered={}", room.route(),
                        line != null, RailServices.routes().stream().map(LineDispatch.Route::name).toList(),
                        RackStructure.installed(level, room.rack(), Direction.SOUTH, true), computer.powered());
                }
                ready = false;
                continue;
            }
            line.route = route.id();
            line.enabled = true;
            line.admin = true;
            line.interval = 150;
            line.defaultDwell = 20;
            data.setDirty();
            // A board returns to its desktop when it is first registered, so keep opening the app until it shows.
            ready &= open(level, room.monitor(), RailDesktopApps.MONITOR) & open(level, room.control(), RailDesktopApps.CONTROL);
        }
        if (ready) {
            LogUtils.getLogger().info("DISPATCH TEST WORLD control rooms are running");
        }
        return ready;
    }

    private static BlockPos board(ServerLevel level, BlockPos root, int width, int height) {
        Direction right = Direction.SOUTH.getCounterClockWise();
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                // The power board is the terminal corner (back, bottom, far end); it feeds the whole board.
                var block = x == width - 1 && y == 0 ? FSBlocks.POWER_BOARD : FSBlocks.DISPLAY_BOARD;
                level.setBlock(root.relative(right, x).above(y),
                    block.get().defaultBlockState().setValue(DisplayBoardBlock.FACING, Direction.SOUTH), 3);
            }
        }
        BoardStructure.rebuild(level, root);
        return root.relative(right, width - 1);
    }

    private static void power(ServerLevel level, BlockPos load, BlockPos source, int volts) {
        Block battery = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("electroenergetics:creative_battery"));
        level.setBlock(source, battery.defaultBlockState(), 3);
        // The battery's own voltage setting is the value CEE keeps; the device follows it.
        var sourceEntity = (com.simibubi.create.foundation.blockEntity.SmartBlockEntity) level.getBlockEntity(source);
        var setting = (com.george_vi.electroenergetics.foundation.scroll_value.VoltageScrollValueBehaviour) sourceEntity
            .getBehaviour(com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour.TYPE);
        setting.setValue(volts * 1000);
        var infrastructure = com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData.load(level);
        infrastructure.registerOrUpdateNodes(load, List.of(0, 1));
        infrastructure.registerOrUpdateNodes(source, List.of(0, 1));
        var device = com.george_vi.electroenergetics.devices.device.DevicesSavedData.load(level).getDevice(source,
            com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice.class);
        device.voltage = volts;
        device.acFrequency = 0;
        var wire = com.george_vi.electroenergetics.CEEWireTypes.IRON_BUS.get();
        for (int node = 0; node < 2; node++) {
            infrastructure.connect(new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, source),
                new com.george_vi.electroenergetics.foundation.nodes.InWorldNode(node, load), wire);
        }
    }

    /** Registers a board with the rack as the info link tool does (CFS 1.0.3 and later; Display Links no longer connect screens). */
    private static void register(ServerLevel level, BlockPos terminal, BlockPos board) {
        if (level.getBlockEntity(terminal) instanceof ControlComputerEntity computer
                && level.getBlockEntity(board) instanceof DisplayBoardBlockEntity panel) {
            var controller = panel.controller() == null ? panel : panel.controller();
            if (!controller.registerWith(computer)) {
                throw new IllegalStateException("The dispatch room board at " + board + " could not be registered");
            }
        }
    }

    private static boolean open(ServerLevel level, BlockPos root, ComputerApp app) {
        if (!(level.getBlockEntity(root) instanceof DisplayBoardBlockEntity board)) {
            return false;
        }
        var controller = board.controller() == null ? board : board.controller();
        controller.openComputerApp(app);
        return controller.visibleComputerApp() == app;
    }

    // ---- verification ----

    private static void observe(ServerLevel level) {
        for (var train : TRAINS) {
            var station = train.getCurrentStation();
            var visits = VISITS.computeIfAbsent(train.id, id -> new ArrayList<>());
            if (station != null && (visits.isEmpty() || !visits.getLast().equals(station.name))) {
                visits.add(station.name);
            }
            String here = station == null ? null : station.name + "/" + station.id.toString().substring(0, 4);
            String before = AT.get(train.id);
            if (!java.util.Objects.equals(here, before)) {
                LogUtils.getLogger().info("DISPATCH TEST WORLD EVENT t={} {} {} {} speed={}", level.getGameTime() - started, train.name.getString(),
                    here == null ? "depart" : "arrive", here == null ? before : here, Math.round(Math.abs(train.speed) * 72));
                if (here == null) {
                    AT.remove(train.id);
                } else {
                    AT.put(train.id, here);
                }
            }
        }
        var trace = System.getProperty("createtraincontrol.dispatchTestWorld.trace");
        if (trace != null) {
            var part = trace.split(":");
            long at = level.getGameTime() - started;
            for (var train : TRAINS) {
                var state = net.createtraincontrol.train.TrainTraction.state(train);
                if (state != null && train.name.getString().equals(part[0]) && at >= Long.parseLong(part[1]) && at <= Long.parseLong(part[2])) {
                    long now = net.createtraincontrol.train.TrainTraction.currentTick();
                    LogUtils.getLogger().info("DISPATCH TEST WORLD TRACE t={} {} speed={} target={} bc={} mr={} ease={} demand={} mech={} pattern={} pace={} braking={}", at,
                        train.name.getString(), String.format("%.4f", train.speed), String.format("%.3f", train.targetSpeed),
                        Math.round(state.air.brakeCylinder()), Math.round(state.air.mainReservoir()), state.easeUntil - now, state.demandUntil - now,
                        Math.round(state.mechanicalWatts), state.protection.pattern(), String.format("%.2f", LineDispatch.state(train.id)[0]),
                        state.protection.braking());
                }
            }
        }
        if (Boolean.getBoolean("createtraincontrol.dispatchTestWorld.air")) {
            for (var train : TRAINS) {
                var state = net.createtraincontrol.train.TrainTraction.state(train);
                if (state == null) {
                    continue;
                }
                double now = state.air.mainReservoir(), before = MR.getOrDefault(train.id, now);
                MR.put(train.id, now);
                if (before - now > 3) {
                    LogUtils.getLogger().info("DISPATCH TEST WORLD AIRDROP t={} {} mr {}->{} bc={} speed={} target={} throttle={} dest={} {} blocks signal={} {}",
                        level.getGameTime() - started, train.name.getString(), Math.round(before), Math.round(now), Math.round(state.air.brakeCylinder()),
                        String.format("%.3f", train.speed), String.format("%.3f", train.targetSpeed), String.format("%.2f", train.throttle),
                        train.navigation.destination == null ? "-" : train.navigation.destination.name, Math.round(train.navigation.distanceToDestination),
                        train.navigation.waitingForSignal != null, DispatchProvingLine.diagnose(train));
                }
            }
        }
        if (Boolean.getBoolean("createtraincontrol.dispatchTestWorld.air") && level.getGameTime() % 40 == 0) {
            for (var train : TRAINS) {
                var state = net.createtraincontrol.train.TrainTraction.state(train);
                if (state != null) {
                    LogUtils.getLogger().info("DISPATCH TEST WORLD AIR t={} {} mr={} bc={} v={} comp={}", level.getGameTime() - started,
                        train.name.getString(), Math.round(state.air.mainReservoir()), Math.round(state.air.brakeCylinder()),
                        Math.round(Math.abs(train.speed) * 72), state.air.compressorRunning());
                }
            }
        }
        for (var train : TRAINS) {
            // A train standing between stations for a long time: say what it waits for.
            if (train.getCurrentStation() == null && Math.abs(train.speed) < 0.01 && !train.derailed) {
                long since = STILL.merge(train.id, 1L, Long::sum);
                if (since % 300 == 0) {
                    LogUtils.getLogger().info("DISPATCH TEST WORLD STALL t={} {} {} ticks: {} || {}", level.getGameTime() - started,
                        train.name.getString(), since, DispatchProvingLine.diagnose(train), DispatchProvingLine.blocks(TRAINS));
                }
            } else {
                STILL.remove(train.id);
            }
        }
        if (level.getGameTime() % 4000 == 0) {
            for (var train : TRAINS) {
                LogUtils.getLogger().info("DISPATCH TEST WORLD {}: {} km/h at {}, managed={}, fuel={} mB, visits={}", train.name.getString(),
                    Math.round(Math.abs(train.speed) * 72), train.getCurrentStation() == null ? "-" : train.getCurrentStation().name,
                    RailServices.managed(train.id), Math.round(net.createtraincontrol.train.TrainDieselFuel.available(level, train)),
                    VISITS.getOrDefault(train.id, List.of()).size());
            }
        }
    }

    private static void verify(ServerLevel level) {
        var report = new ArrayList<String>();
        boolean passed = true;
        for (int i = 0; i < TRAINS.size(); i++) {
            var train = TRAINS.get(i);
            var visits = VISITS.getOrDefault(train.id, List.of());
            var ends = FLEET[i][1].equals("izumi") ? List.of("仙台", "ひより台") : List.of("球場前", "地鉄本社前");
            boolean ok = !train.derailed && RailServices.managed(train.id) && visits.containsAll(ends);
            passed &= ok;
            report.add(String.format("%s %s: %d stops, ends %s, managed %s, derailed %s, fuel %d mB", train.name.getString(), FLEET[i][1],
                visits.size(), visits.containsAll(ends), RailServices.managed(train.id), train.derailed,
                Math.round(net.createtraincontrol.train.TrainDieselFuel.available(level, train))));
        }
        for (var route : RailServices.routes()) {
            var diagram = RailServices.diagram(route.id(), TRAINS.stream().map(train -> train.id).toList());
            boolean ok = diagram.drawable();
            passed &= ok;
            report.add(String.format("route %s: %d columns, %d blocks, %d signals, %d platforms, %d trains on the diagram", route.name(),
                diagram.columns(), diagram.segments().size(), diagram.signals().size(), diagram.platforms().size(), diagram.marks().size()));
        }
        report.forEach(text -> LogUtils.getLogger().info("DISPATCH TEST WORLD {}", text));
        // Top up fuel so the saved world runs for a long time before it needs a refill.
        var diesel = BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel"));
        for (Train train : TRAINS) {
            for (var carriage : train.carriages) {
                if (carriage.storage != null) {
                    carriage.storage.getFluids().storages.values()
                        .forEach(storage -> storage.fill(new FluidStack(diesel, 32_000), IFluidHandler.FluidAction.EXECUTE));
                }
            }
        }
        try {
            var proof = new JsonObject();
            proof.addProperty("world", WORLD);
            proof.addProperty("passed", passed);
            var lines = new JsonArray();
            report.forEach(lines::add);
            proof.add("report", lines);
            Files.writeString(level.getServer().getWorldPath(LevelResource.ROOT).resolve("dispatch-test-verification.json"),
                new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(proof), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        LogUtils.getLogger().info("DISPATCH TEST WORLD {}", passed ? "PASSED" : "FAILED");
    }
}
