package net.createtraincontrol.dev;

import net.createtraincontrol.registry.CTWires;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.signal.SignalBlockEntity;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackShape;
import net.createtraincontrol.lcd.train.StationNames;
import net.createtraincontrol.train.CeeVoltageSettings;
import net.createtraincontrol.train.HighCapacityCatenary;
import net.createtraincontrol.train.TractionConfig;
import net.createfrontier.registry.FSWires;
import net.createmod.catnip.data.Couple;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Opt-in builder of the Nankai Koya / Semboku world ({@code -PkoyaWorld=build}). It executes the design written by
 * tools/koya/design.py in a fresh flat world on a dedicated server and saves it without any train. Never registered
 * unless the system property is set.
 */
public final class KoyaTestWorld {
    private static final Set<Long> CHUNKS = new HashSet<>();
    private static JsonObject design;
    private static int ticks, stage;
    private static long stageTick;
    private static final List<StationBlockEntity> STATIONS = new ArrayList<>();
    private static final List<String> STATION_NAME = new ArrayList<>();

    private KoyaTestWorld() { }

    private static Block cee(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", id));
    }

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

    private static int i(JsonArray a, int k) {
        return a.get(k).getAsInt();
    }

    private static BlockPos pos(JsonArray a) {
        return new BlockPos(i(a, 0), i(a, 1), i(a, 2));
    }

    private static BlockState state(String text) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), text, false).blockState();
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new IllegalStateException("Bad block state in design: " + text, e);
        }
    }

    public static void tick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().overworld();
        ticks++;
        String mode = System.getProperty("createtraincontrol.koyaWorld");
        if ("build".equals(mode)) {
            build(level);
        } else if ("test".equals(mode)) {
            KoyaTestRun.tick(event);
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // build
    // ---------------------------------------------------------------------------------------------------------

    private static void build(ServerLevel level) {
        var log = LogUtils.getLogger();
        switch (stage) {
            case 0 -> {
                if (ticks < 40) {
                    return;
                }
                try {
                    design = JsonParser.parseString(Files.readString(Path.of(System.getProperty("createtraincontrol.koyaDesign")), StandardCharsets.UTF_8)).getAsJsonObject();
                } catch (IOException e) {
                    throw new IllegalStateException("Cannot read the design", e);
                }
                command(level, "gamerule doDaylightCycle false");
                command(level, "gamerule doWeatherCycle false");
                command(level, "gamerule doMobSpawning false");
                command(level, "weather clear");
                command(level, "time set day");
                JsonArray spawn = design.getAsJsonArray("spawn");
                command(level, "setworldspawn " + i(spawn, 0) + " " + i(spawn, 1) + " " + i(spawn, 2));
                for (JsonElement e : design.getAsJsonArray("runs")) {
                    JsonArray r = e.getAsJsonArray();
                    boolean z = "z".equals(r.get(0).getAsString());
                    int fixed = i(r, 1), a = i(r, 2), b = i(r, 3);
                    if (z) { loadBox(level, fixed - 24, a, fixed + 24, b); } else { loadBox(level, a, fixed - 24, b, fixed + 24); }
                }
                for (JsonElement e : design.getAsJsonArray("beziers")) {
                    JsonArray b = e.getAsJsonArray();
                    loadBox(level, i(b, 0) - 8, i(b, 2) - 8, i(b, 5) + 8, i(b, 7) + 8);
                }
                for (JsonElement e : design.getAsJsonArray("ops")) {
                    JsonArray o = e.getAsJsonArray();
                    if ("fill".equals(o.get(0).getAsString())) { loadBox(level, i(o, 1), i(o, 3), i(o, 4), i(o, 6)); }
                    if ("annulus".equals(o.get(0).getAsString())) {
                        int cx = i(o, 1), cz = i(o, 2), rout = i(o, 4) + 2;
                        loadBox(level, cx - rout, cz - 2, cx + rout, cz + rout);
                    }
                }
                for (JsonElement e : design.getAsJsonArray("cat_lines")) {
                    for (JsonElement p : e.getAsJsonArray()) { JsonArray a = p.getAsJsonArray(); load(level, i(a, 0), i(a, 2)); }
                }
                log.info("KOYA BUILD forced {} chunks", CHUNKS.size());
                stage = 1;
                stageTick = ticks;
            }
            case 1 -> {
                if (ticks - stageTick < 100) {
                    return;
                }
                long t0 = System.nanoTime();
                int blocks = 0;
                for (JsonElement e : design.getAsJsonArray("ops")) {
                    JsonArray o = e.getAsJsonArray();
                    String kind = o.get(0).getAsString();
                    if ("fill".equals(kind)) {
                        BlockState s = state(o.get(7).getAsString());
                        for (int x = i(o, 1); x <= i(o, 4); x++) {
                            for (int y = i(o, 2); y <= i(o, 5); y++) {
                                for (int z = i(o, 3); z <= i(o, 6); z++) {
                                    level.setBlock(new BlockPos(x, y, z), s, 2);
                                    blocks++;
                                }
                            }
                        }
                    } else if ("annulus".equals(kind)) {
                        // cells whose centre lies between two radii around (cx, cz), within a quarter turn measured from +x towards +z
                        int cx = i(o, 1), cz = i(o, 2);
                        double rin = o.get(3).getAsDouble(), rout = o.get(4).getAsDouble();
                        double a0 = Math.toRadians(o.get(5).getAsDouble()), a1 = Math.toRadians(o.get(6).getAsDouble());
                        int y0 = i(o, 7), y1 = i(o, 8), xmax = i(o, 10);
                        BlockState s = state(o.get(9).getAsString());
                        for (int x = (int) Math.floor(cx - rout) - 1; x <= cx + rout + 1; x++) {
                            if (x > xmax) { continue; }
                            for (int z = (int) Math.floor(cz - rout) - 1; z <= cz + rout + 1; z++) {
                                double dx = x - cx, dz = z - cz, d = Math.hypot(dx, dz);
                                if (d < rin || d >= rout) { continue; }
                                double a = Math.atan2(dz, dx);
                                if (a < a0 - 1e-6 || a > a1 + 1e-6) { continue; }
                                for (int y = y0; y <= y1; y++) {
                                    level.setBlock(new BlockPos(x, y, z), s, 2);
                                    blocks++;
                                }
                            }
                        }
                    } else if ("set".equals(kind)) {
                        level.setBlock(new BlockPos(i(o, 1), i(o, 2), i(o, 3)), state(o.get(4).getAsString()), 2);
                        blocks++;
                    } else if ("sign".equals(kind) || "wallsign".equals(kind)) {
                        BlockPos at = new BlockPos(i(o, 1), i(o, 2), i(o, 3));
                        BlockState sign = "sign".equals(kind)
                            ? Blocks.OAK_SIGN.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, i(o, 4))
                            : Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, net.minecraft.core.Direction.byName(o.get(4).getAsString()));
                        level.setBlock(at, sign, 2);
                        if (level.getBlockEntity(at) instanceof SignBlockEntity entity) {
                            var text = entity.getFrontText();
                            JsonArray lines = o.get(5).getAsJsonArray();
                            for (int n = 0; n < Math.min(4, lines.size()); n++) {
                                text = text.setMessage(n, Component.literal(lines.get(n).getAsString()));
                            }
                            entity.setText(text, true);
                            entity.setChanged();
                        }
                        blocks++;
                    }
                }
                log.info("KOYA BUILD structures: {} blocks in {} ms", blocks, (System.nanoTime() - t0) / 1_000_000);
                stage = 2;
            }
            case 2 -> {
                long t0 = System.nanoTime();
                int count = 0;
                for (JsonElement e : design.getAsJsonArray("runs")) {
                    JsonArray r = e.getAsJsonArray();
                    boolean alongZ = "z".equals(r.get(0).getAsString());
                    int fixed = i(r, 1), a = i(r, 2), b = i(r, 3), y = i(r, 4);
                    BlockState track = AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, alongZ ? TrackShape.ZO : TrackShape.XO);
                    for (int n = a; n <= b; n++) {
                        level.setBlock(alongZ ? new BlockPos(fixed, y, n) : new BlockPos(n, y, fixed), track, 3);
                        count++;
                    }
                }
                log.info("KOYA BUILD track runs: {} blocks in {} ms", count, (System.nanoTime() - t0) / 1_000_000);
                stage = 3;
            }
            case 3 -> {
                long t0 = System.nanoTime();
                int count = 0;
                var trackBlock = (TrackBlock) AllBlocks.TRACK.get();
                for (JsonElement e : design.getAsJsonArray("beziers")) {
                    JsonArray b = e.getAsJsonArray();
                    BlockPos first = new BlockPos(i(b, 0), i(b, 1), i(b, 2)), second = new BlockPos(i(b, 5), i(b, 6), i(b, 7));
                    Vec3 axisA = new Vec3(b.get(3).getAsDouble(), 0, b.get(4).getAsDouble()), axisB = new Vec3(b.get(8).getAsDouble(), 0, b.get(9).getAsDouble());
                    for (var node : new Object[][] {{first, axisA}, {second, axisB}}) {
                        BlockPos p = (BlockPos) node[0];
                        Vec3 axis = (Vec3) node[1];
                        level.setBlock(p, AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, axis.x != 0 ? TrackShape.XO : TrackShape.ZO).setValue(TrackBlock.HAS_BE, true), 3);
                    }
                    var connection = new BezierConnection(Couple.create(first, second),
                        Couple.create(trackBlock.getCurveStart(level, first, level.getBlockState(first), axisA), trackBlock.getCurveStart(level, second, level.getBlockState(second), axisB)),
                        Couple.create(axisA, axisB), Couple.create(new Vec3(0, 1, 0), new Vec3(0, 1, 0)), true, false, com.simibubi.create.content.trains.track.TrackMaterial.ANDESITE);
                    ((TrackBlockEntity) level.getBlockEntity(first)).addConnection(connection);
                    ((TrackBlockEntity) level.getBlockEntity(second)).addConnection(connection.secondary());
                    count++;
                }
                log.info("KOYA BUILD bezier connections: {} in {} ms", count, (System.nanoTime() - t0) / 1_000_000);
                stage = 4;
            }
            case 4 -> {
                long t0 = System.nanoTime();
                var girder = AllBlocks.METAL_GIRDER.getDefaultState();
                int count = 0;
                for (JsonElement e : design.getAsJsonArray("masts")) {
                    JsonObject m = e.getAsJsonObject();
                    int x = m.get("x").getAsInt(), z = m.get("z").getAsInt(), base = m.get("base").getAsInt(), top = m.get("top").getAsInt();
                    level.setBlock(new BlockPos(x, base - 1, z), Blocks.POLISHED_ANDESITE.defaultBlockState(), 2);
                    for (int y = base; y <= top; y++) {
                        level.setBlock(new BlockPos(x, y, z), girder, 2);
                        count++;
                    }
                    for (JsonElement arm : m.getAsJsonArray("arms")) {
                        level.setBlock(pos(arm.getAsJsonArray()), girder, 2);
                        count++;
                    }
                }
                for (JsonElement e : design.getAsJsonArray("cat_lines")) {
                    for (JsonElement p : e.getAsJsonArray()) {
                        level.setBlock(pos(p.getAsJsonArray()), cee("catenary_holder").defaultBlockState(), 3);
                        count++;
                    }
                }
                for (JsonElement e : design.getAsJsonArray("feeders")) {
                    JsonObject f = e.getAsJsonObject();
                    BlockPos source = new BlockPos(f.get("x").getAsInt(), f.get("y").getAsInt(), f.get("z").getAsInt());
                    level.setBlock(source, cee("creative_battery").defaultBlockState(), 3);
                    level.setBlock(source.east().below(), Blocks.DIRT.defaultBlockState(), 3);
                    level.setBlock(source.east(), cee("ground_rod").defaultBlockState(), 3);
                    sign(level, source.above(), "DC " + design.get("volts").getAsInt() + " V", "Feeder", "High capacity wire");
                }
                log.info("KOYA BUILD masts and holders: {} blocks in {} ms", count, (System.nanoTime() - t0) / 1_000_000);
                stage = 5;
            }
            case 5 -> {
                for (JsonElement e : design.getAsJsonArray("stations")) {
                    JsonObject s = e.getAsJsonObject();
                    BlockPos at = new BlockPos(s.get("sx").getAsInt(), s.get("sy").getAsInt(), s.get("sz").getAsInt());
                    BlockPos target = new BlockPos(s.get("tx").getAsInt(), s.get("ty").getAsInt(), s.get("tz").getAsInt());
                    level.setBlock(at, AllBlocks.TRACK_STATION.getDefaultState(), 3);
                    var station = (StationBlockEntity) level.getBlockEntity(at);
                    var tag = new CompoundTag();
                    tag.put("TargetTrack", NbtUtils.writeBlockPos(target.subtract(at)));
                    tag.putBoolean("TargetDirection", s.get("positive").getAsBoolean());
                    tag.putBoolean("Ortho", true);
                    station.edgePoint.read(tag, level.registryAccess(), false);
                    station.setChanged();
                    STATIONS.add(station);
                    STATION_NAME.add(s.get("name").getAsString());
                }
                int signals = 0;
                for (JsonElement e : design.getAsJsonArray("signals")) {
                    JsonObject s = e.getAsJsonObject();
                    BlockPos at = new BlockPos(s.get("sx").getAsInt(), s.get("sy").getAsInt(), s.get("sz").getAsInt());
                    BlockPos target = new BlockPos(s.get("tx").getAsInt(), s.get("ty").getAsInt(), s.get("tz").getAsInt());
                    level.setBlock(at, AllBlocks.TRACK_SIGNAL.getDefaultState(), 3);
                    var signal = (SignalBlockEntity) level.getBlockEntity(at);
                    var tag = new CompoundTag();
                    tag.put("TargetTrack", NbtUtils.writeBlockPos(target.subtract(at)));
                    tag.putBoolean("TargetDirection", s.get("positive").getAsBoolean());
                    tag.putBoolean("Ortho", true);
                    signal.edgePoint.read(tag, level.registryAccess(), false);
                    signal.setChanged();
                    signals++;
                }
                log.info("KOYA BUILD {} stations, {} signals placed", STATIONS.size(), signals);
                stage = 6;
                stageTick = ticks;
            }
            case 6 -> {
                if (ticks - stageTick < 100 || ticks % 20 != 0) {
                    return;
                }
                long missing = STATIONS.stream().filter(s -> s.getStation() == null).count();
                if (missing > 0) {
                    log.info("KOYA BUILD waiting for native track propagation: {} stations pending", missing);
                    if (ticks - stageTick > 6000) {
                        throw new IllegalStateException("Stations never joined the track graph: " + missing);
                    }
                    return;
                }
                for (int n = 0; n < STATIONS.size(); n++) {
                    STATIONS.get(n).updateName(STATION_NAME.get(n));
                }
                var names = StationNames.get(level.getServer());
                for (var entry : design.getAsJsonObject("names").entrySet()) {
                    JsonObject n = entry.getValue().getAsJsonObject();
                    names.set(entry.getKey(), new StationNames.Spellings(n.get("kanji").getAsString(), n.get("kana").getAsString(), n.get("en").getAsString()));
                }
                names.setDirty();
                stage = 7;
            }
            case 7 -> {
                electrify(level);
                stage = 8;
                stageTick = ticks;
            }
            case 8 -> {
                if (ticks - stageTick < 100) {
                    return;
                }
                log.info("KOYA BUILD track graphs: {}", Create.RAILWAYS.trackNetworks.size());
                if (Create.RAILWAYS.trackNetworks.size() != 1) {
                    throw new IllegalStateException("The line must be one connected track graph, found " + Create.RAILWAYS.trackNetworks.size());
                }
                TractionConfig.NOMINAL_VOLTAGE.set(design.get("volts").getAsDouble());
                TractionConfig.SPEC.save();
                Create.RAILWAYS.markTracksDirty();
                for (long packed : CHUNKS) {
                    level.setChunkForced(ChunkPos.getX(packed), ChunkPos.getZ(packed), false);
                }
                level.getServer().saveEverything(false, true, true);
                log.info("KOYA BUILD READY");
                level.getServer().halt(false);
                stage = 9;
            }
            default -> { }
        }
    }

    private static void electrify(ServerLevel level) {
        var log = LogUtils.getLogger();
        var wires = InfrastructureSavedData.load(level);
        Set<String> done = new HashSet<>();
        int spans = 0;
        for (JsonElement e : design.getAsJsonArray("cat_lines")) {
            JsonArray line = e.getAsJsonArray();
            for (int n = 1; n < line.size(); n++) {
                if (connect(wires, done, pos(line.get(n - 1).getAsJsonArray()), pos(line.get(n).getAsJsonArray()))) { spans++; }
            }
        }
        int bonds = 0;
        for (JsonElement e : design.getAsJsonArray("bonds")) {
            JsonArray pair = e.getAsJsonArray();
            if (connect(wires, done, pos(pair.get(0).getAsJsonArray()), pos(pair.get(1).getAsJsonArray()))) { bonds++; }
        }
        double volts = design.get("volts").getAsDouble();
        int feeders = 0;
        for (JsonElement e : design.getAsJsonArray("feeders")) {
            JsonObject f = e.getAsJsonObject();
            BlockPos source = new BlockPos(f.get("x").getAsInt(), f.get("y").getAsInt(), f.get("z").getAsInt());
            BlockPos holder = pos(f.getAsJsonArray("holder"));
            CeeVoltageSettings.set(level, source, volts);
            wires.connect(new InWorldNode(0, source), new InWorldNode(0, source.east()), CTWires.HIGH_CAPACITY.get());
            wires.connect(new InWorldNode(1, source), new InWorldNode(0, holder), CTWires.HIGH_CAPACITY.get());
            feeders++;
        }
        log.info("KOYA BUILD electrified: {} spans, {} bonds, {} feeders at {} V", spans, bonds, feeders, volts);
    }

    private static boolean connect(InfrastructureSavedData wires, Set<String> done, BlockPos a, BlockPos b) {
        String key = a.asLong() < b.asLong() ? a.asLong() + ":" + b.asLong() : b.asLong() + ":" + a.asLong();
        if (!done.add(key)) {
            return false;
        }
        HighCapacityCatenary.connect(wires, a, b);
        return true;
    }

    private static void sign(ServerLevel level, BlockPos pos, String... lines) {
        level.setBlock(pos, Blocks.OAK_SIGN.defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            var text = sign.getFrontText();
            for (int n = 0; n < Math.min(4, lines.length); n++) {
                text = text.setMessage(n, Component.literal(lines[n]));
            }
            sign.setText(text, true);
            sign.setChanged();
        }
    }
}
