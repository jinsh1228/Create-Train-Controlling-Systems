package net.createtraincontrol.client;

import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTWires;

import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;
import net.createmod.catnip.data.Couple;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TractionConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

/** Opt-in save builder: real native tracks, curves, signals, stations and assembled trains. Never runs in ordinary saves. */
public final class LongDistanceRailwayWorld {
    private static final int Y = -60;
    private static final int CATENARY_HEIGHT = 9;
    /** Release label of the distributable save. */
    public static final String VERSION = "0.22.1";
    /** Catenary voltage of every test feeder; the server's nominal traction voltage is set to match. */
    public static final double VOLTS = 10_000;
    /** Height of the summit on the unpowered branch, reached by two vertical S-curves. */
    private static final int HILL = 8;
    private static final String[] NAMES = {"Diesel", "GTO", "IGBT", "SiC"};
    private static final List<Train> TRAINS = new ArrayList<>();
    private static final List<StationBlockEntity> STATIONS = new ArrayList<>();
    private static final List<List<BlockPos>> CATENARIES = new ArrayList<>();
    private static final Set<Long> CHUNKS = new HashSet<>();
    private static final java.util.Map<BlockPos, String> STATION_NAMES = new java.util.HashMap<>();
    private static final List<BlockPos[]> SOURCES = new ArrayList<>();
    private static final List<BlockPos[]> MASTS = new ArrayList<>();
    private static final List<BlockPos> LIMIT_SIGNS = new ArrayList<>();
    private static int ticks;
    private static boolean built, assembled, ready;

    private LongDistanceRailwayWorld() { }

    private static Block cee(String name) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", name));
    }

    private static void command(ServerLevel level, String text) {
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withSuppressedOutput(), text);
    }

    private static void load(ServerLevel level, BlockPos pos) {
        ChunkPos chunk = new ChunkPos(pos);
        if (CHUNKS.add(chunk.toLong())) {
            level.setChunkForced(chunk.x, chunk.z, true);
        }
    }

    private static void bed(ServerLevel level, BlockPos pos) {
        load(level, pos);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlock(pos.offset(dx, -1, dz), Blocks.GRAVEL.defaultBlockState(), 2);
            }
        }
    }

    private static void track(ServerLevel level, BlockPos pos, TrackShape shape) {
        bed(level, pos);
        level.setBlock(pos, AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, shape), 3);
    }

    private static List<Vec3> straight(ServerLevel level, int x1, int z1, int x2, int z2) {
        return straight(level, x1, z1, x2, z2, Y);
    }

    private static List<Vec3> straight(ServerLevel level, int x1, int z1, int x2, int z2, int y) {
        List<Vec3> samples = new ArrayList<>();
        int length = Math.abs(x2 - x1) + Math.abs(z2 - z1);
        for (int n = 0; n <= length; n++) {
            var pos = new BlockPos(x1 + Integer.signum(x2 - x1) * n, y, z1 + Integer.signum(z2 - z1) * n);
            track(level, pos, z1 == z2 ? TrackShape.XO : TrackShape.ZO);
            embank(level, pos);
            samples.add(pos.getBottomCenter());
        }
        return samples;
    }

    /** Fills the ground under a raised track so the grade sits on a solid embankment. */
    private static void embank(ServerLevel level, BlockPos pos) {
        for (int y = Y - 1; y < pos.getY() - 1; y++) {
            for (int d = -2; d <= 2; d++) {
                level.setBlock(new BlockPos(pos.getX(), y, pos.getZ() + d), Blocks.GRAVEL.defaultBlockState(), 2);
            }
        }
    }

    private static List<Vec3> curve(ServerLevel level, BlockPos first, Direction outwardFirst, BlockPos second, Direction outwardSecond) {
        for (var pair : List.of(java.util.Map.entry(first, outwardFirst), java.util.Map.entry(second, outwardSecond))) {
            bed(level, pair.getKey());
            level.setBlock(pair.getKey(), AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE,
                pair.getValue().getAxis() == Direction.Axis.X ? TrackShape.XO : TrackShape.ZO).setValue(TrackBlock.HAS_BE, true), 3);
        }
        var track = (TrackBlock)AllBlocks.TRACK.get();
        Vec3 axisA = Vec3.atLowerCornerOf(outwardFirst.getNormal()), axisB = Vec3.atLowerCornerOf(outwardSecond.getNormal());
        var connection = new BezierConnection(Couple.create(first, second),
            Couple.create(track.getCurveStart(level, first, level.getBlockState(first), axisA), track.getCurveStart(level, second, level.getBlockState(second), axisB)),
            Couple.create(axisA, axisB), Couple.create(new Vec3(0, 1, 0), new Vec3(0, 1, 0)), true, false, TrackMaterial.ANDESITE);
        List<Vec3> samples = new ArrayList<>();
        int count = (int)Math.ceil(connection.getLength() * 2);
        for (int n = 0; n <= count; n++) {
            Vec3 point = connection.getPosition((double)n / count);
            samples.add(point);
            bed(level, BlockPos.containing(point));
            embank(level, BlockPos.containing(point));
        }
        ((TrackBlockEntity)level.getBlockEntity(first)).addConnection(connection);
        ((TrackBlockEntity)level.getBlockEntity(second)).addConnection(connection.secondary());
        return samples;
    }

    private static void catenary(ServerLevel level, List<Vec3> path) {
        List<BlockPos> holders = new ArrayList<>();
        Vec3 previous = null;
        double since = 16;
        for (Vec3 point : path) {
            if (previous != null) { since += point.distanceTo(previous); }
            previous = point;
            if (since < 15.5) { continue; }
            since = 0;
            BlockPos holder = BlockPos.containing(point).above(CATENARY_HEIGHT);
            if (holders.contains(holder)) { continue; }
            load(level, holder);
            level.setBlock(holder, cee("catenary_holder").defaultBlockState(), 3);
            Vec3 tangent = path.get(Math.min(path.size() - 1, path.indexOf(point) + 1)).subtract(point);
            MASTS.add(new BlockPos[] {holder, Math.abs(tangent.x) >= Math.abs(tangent.z) ? new BlockPos(0, 0, -3) : new BlockPos(3, 0, 0)});
            holders.add(holder);
        }
        CATENARIES.add(holders);
    }

    private static void supportCatenaries(ServerLevel level) {
        for (BlockPos[] data : MASTS) {
            BlockPos holder = data[0], offset = data[1];
            BlockPos mast = holder.offset(offset).atY(Y);
            if (!level.getBlockState(mast).isAir()) { mast = holder.subtract(offset).atY(Y); }
            if (!level.getBlockState(mast).isAir()) { continue; }
            level.setBlock(mast.below(), Blocks.POLISHED_ANDESITE.defaultBlockState(), 2);
            for (int y = Y; y < holder.getY(); y++) {
                level.setBlock(new BlockPos(mast.getX(), y, mast.getZ()), AllBlocks.METAL_GIRDER.getDefaultState(), 2);
            }
            int distance = Math.abs(mast.getX() - holder.getX()) + Math.abs(mast.getZ() - holder.getZ());
            for (int n = 0; n < distance; n++) {
                level.setBlock(new BlockPos(mast.getX() + Integer.signum(holder.getX() - mast.getX()) * n,
                    holder.getY() - 1, mast.getZ() + Integer.signum(holder.getZ() - mast.getZ()) * n), AllBlocks.METAL_GIRDER.getDefaultState(), 2);
            }
        }
    }

    private static void station(ServerLevel level, int x, int z, boolean positive, String name) {
        station(level, x, Y, z, positive, name);
    }

    private static void station(ServerLevel level, int x, int y, int z, boolean positive, String name) {
        BlockPos target = new BlockPos(x, y, z), pos = target.offset(0, 0, positive ? -4 : 4);
        level.setBlock(pos.below(), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
        level.setBlock(pos, AllBlocks.TRACK_STATION.getDefaultState(), 3);
        var station = (StationBlockEntity)level.getBlockEntity(pos);
        var tag = new CompoundTag();
        tag.put("TargetTrack", NbtUtils.writeBlockPos(target.subtract(pos)));
        tag.putBoolean("TargetDirection", positive);
        tag.putBoolean("Ortho", true);
        station.edgePoint.read(tag, level.registryAccess(), false);
        STATION_NAMES.put(pos, name);
        station.setChanged();
        STATIONS.add(station);
        for (int px = x - 16; px <= x + 16; px++) {
            for (int dz = 3; dz <= 7; dz++) {
                level.setBlock(new BlockPos(px, y - 1, z + (positive ? -dz : dz)), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
            }
        }
        sign(level, pos.above(), name, positive ? "WESTBOUND" : "EASTBOUND", "Create station", "CFS " + VERSION);
    }

    private static void sign(ServerLevel level, BlockPos pos, String... lines) {
        level.setBlock(pos, Blocks.OAK_SIGN.defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            var text = sign.getFrontText();
            for (int i = 0; i < Math.min(4, lines.length); i++) { text = text.setMessage(i, Component.literal(lines[i])); }
            sign.setText(text, true);
            sign.setChanged();
        }
    }

    private static void signalPair(ServerLevel level, int x, int z) {
        BlockPos target = new BlockPos(x, Y, z);
        for (boolean positive : new boolean[] {false, true}) {
            BlockPos pos = target.offset(0, 0, positive ? -2 : 2);
            level.setBlock(pos.below(), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
            level.setBlock(pos, AllBlocks.TRACK_SIGNAL.getDefaultState(), 3);
            var signal = (com.simibubi.create.content.trains.signal.SignalBlockEntity)level.getBlockEntity(pos);
            var tag = new CompoundTag();
            tag.put("TargetTrack", NbtUtils.writeBlockPos(target.subtract(pos)));
            tag.putBoolean("TargetDirection", positive);
            tag.putBoolean("Ortho", true);
            signal.edgePoint.read(tag, level.registryAccess(), false);
            signal.setChanged();
        }
    }

    /**
     * A native speed limit point on an X-axis track. {@code positive} is the same direction flag as the stations and
     * signals: false governs eastbound trains, true westbound ones. 0 km/h lifts the limit.
     */
    private static void limitSign(ServerLevel level, int x, int y, int z, boolean positive, int kilometresPerHour) {
        BlockPos target = new BlockPos(x, y, z), pos = null;
        for (int dz : new int[] {-2, 2, -5, 5, -6, 6}) {
            BlockPos candidate = target.offset(0, 0, dz);
            if (level.getBlockState(candidate).isAir() && level.getBlockState(candidate.above()).isAir()) {
                pos = candidate;
                break;
            }
        }
        if (pos == null) {
            throw new IllegalStateException("No clear site for a speed limit sign near " + target);
        }
        load(level, pos);
        embank(level, pos);
        level.setBlock(pos.below(), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
        // The board faces the trains it governs, as when a driver places it facing the way they run.
        level.setBlock(pos, CTBlocks.SPEED_LIMIT_SIGN.get().defaultBlockState()
            .setValue(net.createtraincontrol.block.SpeedLimitSignBlock.FACING, positive ? Direction.EAST : Direction.WEST)
            .setValue(net.createtraincontrol.block.SpeedLimitSignBlock.END, kilometresPerHour <= 0), 3);
        var sign = (net.createtraincontrol.block.entity.SpeedLimitSignBlockEntity)level.getBlockEntity(pos);
        var tag = new CompoundTag();
        tag.put("TargetTrack", NbtUtils.writeBlockPos(target.subtract(pos)));
        tag.putBoolean("TargetDirection", positive);
        tag.putBoolean("Ortho", true);
        sign.edgePoint.read(tag, level.registryAccess(), false);
        sign.limit(kilometresPerHour);
        sign.setChanged();
        LIMIT_SIGNS.add(pos);
    }

    /** Speed limits for both directions: the trunk curves, the depot throat and the hill halt on the branch. */
    private static void speedLimits(ServerLevel level) {
        limitSign(level, 490, Y, 96, false, 60);
        limitSign(level, 790, Y, 480, false, 0);
        limitSign(level, 790, Y, 492, true, 60);
        limitSign(level, 470, Y, 108, true, 0);
        for (int lane = 0; lane < 4; lane++) {
            limitSign(level, 24, Y, lane * 16, false, 25);
        }
        limitSign(level, 312, Y, 96, false, 0);
        limitSign(level, 2080, Y + HILL, 480, false, 45);
        limitSign(level, 2250, Y + HILL, 480, false, 0);
        limitSign(level, 2260, Y + HILL, 480, true, 45);
        limitSign(level, 2070, Y + HILL, 480, true, 0);
    }

    public static void build(ServerLevel level) {
        command(level, "gamerule doDaylightCycle false");
        command(level, "gamerule doWeatherCycle false");
        command(level, "gamerule doMobSpawning false");
        command(level, "weather clear");
        command(level, "time set day");
        command(level, "setworldspawn 12 -59 -12");
        List<Vec3> east = new ArrayList<>(), west = new ArrayList<>();
        east.addAll(straight(level, -32, 96, 512, 96));
        east.addAll(curve(level, new BlockPos(512, Y, 96), Direction.EAST, new BlockPos(640, Y, 224), Direction.NORTH));
        east.addAll(straight(level, 640, 225, 640, 351));
        east.addAll(curve(level, new BlockPos(640, Y, 352), Direction.SOUTH, new BlockPos(768, Y, 480), Direction.WEST));
        east.addAll(straight(level, 769, 480, 1792, 480));
        west.addAll(straight(level, -32, 108, 512, 108));
        west.addAll(curve(level, new BlockPos(512, Y, 108), Direction.EAST, new BlockPos(628, Y, 224), Direction.NORTH));
        west.addAll(straight(level, 628, 225, 628, 351));
        west.addAll(curve(level, new BlockPos(628, Y, 352), Direction.SOUTH, new BlockPos(768, Y, 492), Direction.WEST));
        west.addAll(straight(level, 769, 492, 1663, 492));
        west.addAll(curve(level, new BlockPos(1664, Y, 492), Direction.EAST, new BlockPos(1792, Y, 480), Direction.WEST));
        catenary(level, east);
        catenary(level, west);
        // The unpowered branch climbs to the hill halt and descends again: two vertical S-curves of HILL blocks over 128.
        straight(level, 1793, 480, 1919, 480);
        curve(level, new BlockPos(1920, Y, 480), Direction.EAST, new BlockPos(2048, Y + HILL, 480), Direction.WEST);
        straight(level, 2049, 480, 2303, 480, Y + HILL);
        curve(level, new BlockPos(2304, Y + HILL, 480), Direction.EAST, new BlockPos(2432, Y, 480), Direction.WEST);
        straight(level, 2433, 480, 2944, 480);
        // Two widely spaced S-curves join the depot ladder to the outbound main line.
        for (int lane = 0; lane < 4; lane++) {
            int z = lane * 16;
            List<Vec3> siding = new ArrayList<>(straight(level, -32, z, 95, z));
            siding.addAll(curve(level, new BlockPos(96, Y, z), Direction.EAST, new BlockPos(256 + lane * 16, Y, 96), Direction.WEST));
            station(level, 0, z, true, NAMES[lane] + " DEPOT");
            if (lane > 0) { catenary(level, siding); }
        }
        station(level, 448, 96, false, "01 Central EAST");
        station(level, 448, 108, true, "01 Central WEST");
        station(level, 1024, 480, false, "02 Riverside EAST");
        station(level, 1024, 492, true, "02 Riverside WEST");
        station(level, 1536, 480, false, "03 Junction EAST");
        station(level, 1536, 492, true, "03 Junction WEST");
        station(level, 2176, Y + HILL, 480, false, "04 Hill Halt EAST");
        station(level, 2160, Y + HILL, 480, true, "04 Hill Halt WEST");
        station(level, 2880, 480, false, "05 Forest Terminal EAST");
        station(level, 2864, 480, true, "05 Forest Terminal WEST");
        // A broad crossover permits returning trains to choose the other main track near the depot.
        catenary(level, curve(level, new BlockPos(416, Y, 108), Direction.WEST, new BlockPos(320, Y, 96), Direction.EAST));
        supportCatenaries(level);
        prepareSources(level);
        for (int lane = 0; lane < 4; lane++) { signalPair(level, 48, lane * 16); }
        signalPair(level, 480, 96);
        signalPair(level, 480, 108);
        for (int x : new int[] {800, 1200, 1600}) {
            signalPair(level, x, 480);
            signalPair(level, x, 492);
        }
        // No intermediate boundary on the terminal branch: it is one shared, bidirectional block.
        signalPair(level, 1808, 480);
        speedLimits(level);
        for (int x = -8; x <= 72; x++) {
            for (int z = -16; z <= 60; z++) {
                level.setBlock(new BlockPos(x, Y - 1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
            }
        }
        for (int x = -8; x <= 48; x++) {
            for (int z = -8; z <= 56; z++) {
                level.setBlock(new BlockPos(x, Y + CATENARY_HEIGHT + 4, z), Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), 2);
            }
            if (Math.floorMod(x + 8, 16) == 0) {
                for (int z : new int[] {-8, 56}) {
                    for (int up = 0; up < CATENARY_HEIGHT + 4; up++) {
                        level.setBlock(new BlockPos(x, Y + up, z), AllBlocks.METAL_GIRDER.getDefaultState(), 2);
                    }
                }
            }
        }
        for (int lane = 0; lane < 4; lane++) {
            BlockPos parts = new BlockPos(56, Y, lane * 16 + 5);
            level.setBlock(parts, Blocks.BARREL.defaultBlockState(), 3);
            var inventory = level.getBlockEntity(parts);
            if (inventory instanceof net.minecraft.world.Container container) {
                container.setItem(0, AllBlocks.TRAIN_CONTROLS.asStack());
                container.setItem(1, CTBlocks.TRAIN_MONITOR.get().asItem().getDefaultInstance());
                container.setItem(2, CTBlocks.UNDERFLOOR_BATTERY.get().asItem().getDefaultInstance());
            }
            if (inventory instanceof net.minecraft.world.Container container) {
                container.setItem(3, CTBlocks.UNDERFLOOR_ATS.get().asItem().getDefaultInstance());
                container.setItem(4, CTBlocks.SPEED_LIMIT_SIGN.get().asItem().getDefaultInstance());
                container.setItem(5, CTBlocks.UNDERFLOOR_MOTOR.get().asItem().getDefaultInstance());
                container.setItem(6, CTBlocks.TRAIN_LCD.get().asItem().getDefaultInstance());
            }
            sign(level, parts.above(), NAMES[lane] + " maintenance", "Spare cab / ATS", "Battery / LCD", "Schedules paused");
        }
        sign(level, new BlockPos(12, Y, -12), "CFS RAILWAY " + VERSION, "Depot: 4 real trains", "Catenary DC 10000 V", "5 stations / curves");
        sign(level, new BlockPos(16, Y, -12), "Q/Z/X/E/ESC", "T: TASC  P: ATS cut", "Depot exit 25 km/h", "Curves 60 km/h");
        sign(level, new BlockPos(20, Y, -12), "ATS: Diesel/IGBT/SiC", "No ATS: GTO", "LCD on every train", "/weather rain");
        sign(level, new BlockPos(1796, Y, 484), "END OF CATENARY", "Single track branch", "Diesel / battery", "04 Hill / 05 Forest");
        sign(level, new BlockPos(1916, Y, 484), "GRADE: +8 m / 128 m", "Summit: 04 Hill Halt", "Hill halt 45 km/h", "Then descend");
        // The trains are rated for this line: the drive's current pattern and rated current follow the server's nominal voltage.
        TractionConfig.NOMINAL_VOLTAGE.set(VOLTS);
        TractionConfig.SPEC.save();
        // NeoForge keeps server configs per instance; the save carries its own override so the 10 kV rating travels with it.
        try {
            var override = level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("serverconfig");
            java.nio.file.Files.createDirectories(override);
            java.nio.file.Files.copy(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("create_frontier_science-server.toml"),
                override.resolve("create_frontier_science-server.toml"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Could not write the world's traction config override", e);
        }
        command(level, "tp @a 12 -59 -12 0 10");
        for (String item : List.of("create:wrench", "create:goggles", "create:schedule", "create_train_controlling_systems:high_capacity_wire_spool",
            "create_train_controlling_systems:speed_limit_sign", "create_train_controlling_systems:underfloor_ats", "create_train_controlling_systems:underfloor_compressor", "create_train_controlling_systems:underfloor_resistance_controller")) {
            command(level, "give @a " + item);
        }
        built = true;
        LoggerFactory.getLogger(LongDistanceRailwayWorld.class).info("LONG RAIL WORLD built: {} forced route chunks, {} stations, {} catenary paths, {} speed limit signs, nominal {} V",
            CHUNKS.size(), STATIONS.size(), CATENARIES.size(), LIMIT_SIGNS.size(), TractionConfig.NOMINAL_VOLTAGE.get());
    }

    private static StationBlockEntity depot(ServerLevel level, int lane) {
        return (StationBlockEntity)level.getBlockEntity(new BlockPos(0, Y, lane * 16 - 4));
    }

    private static void prepareSources(ServerLevel level) {
        for (List<BlockPos> path : CATENARIES) {
            double distance = 512;
            for (int i = 0; i < path.size(); i++) {
                if (i > 0) { distance += Math.sqrt(path.get(i).distSqr(path.get(i - 1))); }
                if (distance < 500 && i != path.size() - 1) { continue; }
                distance = 0;
                BlockPos holder = path.get(i), source = null;
                for (BlockPos offset : List.of(new BlockPos(0, -CATENARY_HEIGHT, 8), new BlockPos(0, -CATENARY_HEIGHT, -8), new BlockPos(8, -CATENARY_HEIGHT, 0), new BlockPos(-8, -CATENARY_HEIGHT, 0))) {
                    BlockPos candidate = holder.offset(offset);
                    if (level.getBlockState(candidate).isAir() && level.getBlockState(candidate.east()).isAir()) { source = candidate; break; }
                }
                if (source == null) { throw new IllegalStateException("No clear feeder site near " + holder); }
                load(level, source);
                load(level, source.east());
                level.setBlock(source, cee("creative_battery").defaultBlockState(), 3);
                level.setBlock(source.east().below(), Blocks.DIRT.defaultBlockState(), 3);
                level.setBlock(source.east(), cee("ground_rod").defaultBlockState(), 3);
                SOURCES.add(new BlockPos[] {source, holder});
                sign(level, source.above(), "DC " + (int)VOLTS + " V", "High capacity wire", "~512 m trunk spacing", "Test source");
            }
        }
    }

    private static void electrify(ServerLevel level) {
        var wires = InfrastructureSavedData.load(level);
        int spans = 0;
        for (List<BlockPos> path : CATENARIES) {
            for (int i = 1; i < path.size(); i++) {
                net.createtraincontrol.train.HighCapacityCatenary.connect(wires, path.get(i - 1), path.get(i));
                spans++;
            }
        }
        for (BlockPos[] pair : SOURCES) {
            BlockPos source = pair[0], holder = pair[1];
            net.createtraincontrol.train.CeeVoltageSettings.set(level, source, VOLTS);
            wires.connect(new InWorldNode(0, source), new InWorldNode(0, source.east()), CTWires.HIGH_CAPACITY.get());
            wires.connect(new InWorldNode(1, source), new InWorldNode(0, holder), CTWires.HIGH_CAPACITY.get());
        }
        LoggerFactory.getLogger(LongDistanceRailwayWorld.class).info("LONG RAIL WORLD electrified: {} spans / {} actual {} V sources", spans, SOURCES.size(), VOLTS);
    }

    private static void assemble(ServerLevel level, int lane) {
        int z = lane * 16;
        var station = depot(level, lane);
        var direction = station.getAssemblyDirection();
        if (direction != Direction.EAST) {
            throw new IllegalStateException("Unexpected native assembly direction " + direction);
        }
        for (int x = 1; x <= 7; x++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlock(new BlockPos(x, -59, z + dz), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            }
        }
        for (int x : new int[] {1, 7}) {
            level.setBlock(new BlockPos(x, -59, z), AllBlocks.SMALL_BOGEY.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.X), 3);
        }
        Block unit = switch (lane) {
            case 0 -> CTBlocks.UNDERFLOOR_DIESEL.get();
            case 1 -> CTBlocks.UNDERFLOOR_GTO.get();
            case 2 -> CTBlocks.UNDERFLOOR_IGBT.get();
            default -> CTBlocks.UNDERFLOOR_SIC.get();
        };
        level.setBlock(new BlockPos(3, -59, z), unit.defaultBlockState(), 3);
        var equipment = (UnderfloorBlockEntity)level.getBlockEntity(new BlockPos(3, -59, z));
        equipment.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
        equipment.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
        if (lane == 2) {
            equipment.soundProfile(net.createtraincontrol.train.sound.VvvfVariants.TOYO_2100);
        } else if (lane == 3) {
            equipment.soundProfile(net.createtraincontrol.train.sound.VvvfVariants.MITSUBISHI_E235_MT79);
        }
        if (lane != 1) {
            // GTO is the unprotected comparison train; the others carry ATS.
            underfloor(level, new BlockPos(2, -59, z - 1), CTBlocks.UNDERFLOOR_ATS.get(), Blocks.OAK_PLANKS);
        }
        if (lane == 3) {
            // A CFS underfloor motor adds to the two CEE motors.
            underfloor(level, new BlockPos(6, -59, z - 1), CTBlocks.UNDERFLOOR_MOTOR.get(), Blocks.OAK_PLANKS);
        }
        if (lane == 0) {
            var tankPos = new BlockPos(4, -59, z);
            level.setBlock(tankPos, CTBlocks.UNDERFLOOR_TANK.get().defaultBlockState(), 3);
            var tank = (UnderfloorBlockEntity)level.getBlockEntity(tankPos);
            tank.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
            var diesel = BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel"));
            tank.tank().fill(new FluidStack(diesel, 16_000), IFluidHandler.FluidAction.EXECUTE);
            // A native Create fluid tank shares its diesel with the engine as mounted storage.
            var createTankPos = new BlockPos(6, -58, z + 1);
            level.setBlock(createTankPos, AllBlocks.FLUID_TANK.getDefaultState(), 3);
            var createTank = (com.simibubi.create.content.fluids.tank.FluidTankBlockEntity)level.getBlockEntity(createTankPos);
            createTank.getTankInventory().setFluid(new FluidStack(diesel, 8_000));
            createTank.setChanged();
        } else {
            for (int x : new int[] {4, 5}) {
                level.setBlock(new BlockPos(x, -59, z), cee("red_electric_motor").defaultBlockState(), 3);
            }
            for (int up = 2; up < CATENARY_HEIGHT - 3; up++) {
                level.setBlock(new BlockPos(4, Y + up, z), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            }
            level.setBlock(new BlockPos(4, Y + CATENARY_HEIGHT - 3, z), cee("pantograph").defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), 3);
        }
        if (lane > 0) {
            for (int x : new int[] {3, 4, 5, 6}) {
                var batteryPos = new BlockPos(x, -59, z + 1);
                level.setBlock(batteryPos, CTBlocks.UNDERFLOOR_BATTERY.get().defaultBlockState(), 3);
                var battery = (UnderfloorBlockEntity)level.getBlockEntity(batteryPos);
                battery.setMaterial((x == 4 ? Blocks.GLASS : Blocks.OAK_PLANKS).defaultBlockState());
                battery.setConsumedItem((x == 4 ? Blocks.GLASS : Blocks.OAK_PLANKS).asItem().getDefaultInstance());
                battery.restoreBattery(.75);
            }
        }
        if (true) {
            level.setBlock(new BlockPos(5, -58, z - 1), CTBlocks.TRAIN_MONITOR.get().defaultBlockState(), 3);
            level.setBlock(new BlockPos(0, -60, z + 4), CTBlocks.TRAIN_MONITOR.get().defaultBlockState()
                .setValue(net.createtraincontrol.block.TrainMonitorBlock.FACING, Direction.SOUTH), 3);
        }
        // Every train carries a cab LCD; the diesel one stays dark without the CEE auxiliary supply.
        level.setBlock(new BlockPos(3, -58, z - 1), CTBlocks.TRAIN_LCD.get().defaultBlockState(), 3);
        var conductor = AllBlocks.BLAZE_BURNER.getDefaultState().setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SMOULDERING);
        level.setBlock(new BlockPos(2, -58, z), conductor, 3);
        level.setBlock(new BlockPos(1, -58, z), AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), 3);
        level.setBlock(new BlockPos(6, -58, z), conductor, 3);
        level.setBlock(new BlockPos(7, -58, z), AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST), 3);
        var glue = new SuperGlueEntity(level, SuperGlueEntity.span(new BlockPos(1, -59, z - 1), new BlockPos(7, lane == 0 ? -57 : Y + CATENARY_HEIGHT - 3, z + 1)));
        level.addFreshEntity(glue);
        station.enterAssemblyMode(null);
        station.assemble(null);
        station.exitAssemblyMode();
        var train = station.getStation().getPresentTrain();
        if (train == null) {
            throw new IllegalStateException("Native station failed to assemble " + NAMES[lane] + ": " + station.saveWithFullMetadata(level.registryAccess()));
        }
        train.name = Component.literal("CFS " + NAMES[lane] + " test");
        var captured = train.carriages.getFirst().write(new com.simibubi.create.content.trains.graph.DimensionPalette(), level.registryAccess())
            .getCompound("Entity").getCompound("Contraption");
        if (!captured.getBoolean("FrontBlazeConductor") || !captured.getBoolean("BackBlazeConductor")) {
            throw new IllegalStateException("Both driving directions require a native conductor: " + NAMES[lane]);
        }
        List<ScheduleEntry> entries = new ArrayList<>();
        for (String destination : List.of("01 Central EAST", "02 Riverside EAST", "03 Junction EAST", "04 Hill Halt EAST", "05 Forest Terminal EAST",
            "04 Hill Halt WEST", "03 Junction WEST", "02 Riverside WEST", "01 Central WEST", NAMES[lane] + " DEPOT")) {
            var instruction = new DestinationInstruction();
            instruction.getData().putString("Text", destination);
            var delay = new ScheduledDelay();
            delay.getData().putInt("Value", 5);
            entries.add(new ScheduleEntry(instruction, List.of(List.of(delay))));
        }
        train.runtime.setSchedule(new Schedule(entries, true, 0), false);
        train.runtime.paused = true;
        TRAINS.add(train);
        glue.discard();
    }

    private static void underfloor(ServerLevel level, BlockPos pos, Block block, Block top) {
        level.setBlock(pos, block.defaultBlockState(), 3);
        var equipment = (UnderfloorBlockEntity)level.getBlockEntity(pos);
        equipment.setMaterial(top.defaultBlockState());
        equipment.setConsumedItem(top.asItem().getDefaultInstance());
    }

    private static int verifyLane, verificationTicks;
    private static boolean departing, verificationDone;
    private static final Set<String> VISITED = new HashSet<>();
    private static boolean branchBattery;
    /** km/h limits each train actually ran under, and its worst excess over them. */
    private static final Set<Integer> LIMITS_SEEN = new java.util.TreeSet<>();
    private static double worstExcess;
    private static double summitY = Double.NEGATIVE_INFINITY;

    private static void verifyRun(ServerLevel level) {
        if (verificationDone || TRAINS.isEmpty()) { return; }
        verificationTicks++;
        Train train = TRAINS.get(verifyLane);
        if (!departing) {
            level.getServer().tickRateManager().setTickRate(100);
            train.runtime.paused = false;
            departing = true;
            VISITED.clear();
            branchBattery = false;
            LIMITS_SEEN.clear();
            worstExcess = 0;
            summitY = Double.NEGATIVE_INFINITY;
            LoggerFactory.getLogger(LongDistanceRailwayWorld.class).info("LONG RAIL VERIFY start {}", train.name.getString());
        }
        var state = net.createtraincontrol.train.TrainTraction.state(train);
        var station = train.getCurrentStation();
        if (station != null) { VISITED.add(station.name); }
        if (state != null && state.usingBattery && state.voltage < 1 && Math.abs(train.speed) > .02) { branchBattery = true; }
        if (state != null && Double.isFinite(state.protection.limit())) {
            int limit = (int)Math.round(state.protection.limit() * 72);
            LIMITS_SEEN.add(limit);
            // Schedules brake ahead of a lower sign, so the whole train must stay within the limit it runs under.
            worstExcess = Math.max(worstExcess, Math.abs(train.speed) * 72 - limit);
        }
        var leading = train.carriages.getFirst().getLeadingPoint();
        if (leading.node1 != null) { summitY = Math.max(summitY, leading.getPosition(train.graph).y); }
        if (verificationTicks % 100 == 0) {
            LoggerFactory.getLogger(LongDistanceRailwayWorld.class).info("LONG RAIL VERIFY {}: station={}, visited={}, speed={}, volts={}, battery={}, destination={}, distance={}",
                NAMES[verifyLane], station == null ? "-" : station.name, VISITED.size(), train.speed, state == null ? -1 : state.voltage,
                state == null ? false : state.usingBattery, train.navigation.destination == null ? "-" : train.navigation.destination.name, train.navigation.distanceToDestination);
        }
        if (VISITED.contains("05 Forest Terminal EAST") && station == depot(level, verifyLane).getStation()) {
            train.runtime.paused = true;
            if (VISITED.size() < 10 || verifyLane > 0 && !branchBattery) {
                throw new IllegalStateException("Incomplete route or no battery-only branch movement: " + VISITED);
            }
            if (!LIMITS_SEEN.containsAll(List.of(25, 45, 60)) || worstExcess > 3 || summitY < Y + HILL) {
                throw new IllegalStateException("Speed limits or grade not exercised: limits=" + LIMITS_SEEN + ", excess=" + worstExcess + ", summit=" + summitY);
            }
            LoggerFactory.getLogger(LongDistanceRailwayWorld.class).info("LONG RAIL VERIFY PASSED {}: {} visited stops, unpowered battery movement={}, limits={} km/h, worst excess={} km/h, summit Y={}",
                NAMES[verifyLane], VISITED.size(), branchBattery, LIMITS_SEEN, String.format("%.2f", worstExcess), summitY);
            if (++verifyLane == 4) {
                verificationDone = true;
                level.getServer().tickRateManager().setTickRate(20);
                Create.RAILWAYS.markTracksDirty();
                level.getServer().saveEverything(false, true, true);
                LoggerFactory.getLogger(LongDistanceRailwayWorld.class).info("LONG RAIL VERIFY ALL PASSED: all four trains returned to their depot; normal 20 TPS restored");
            } else {
                departing = false;
            }
        }
    }

    public static void tick(ServerLevel level) {
        if (ready) {
            if (Boolean.getBoolean("createtraincontrol.longRailwayVerify")) { verifyRun(level); }
            return;
        }
        if (!built) { return; }
        ticks++;
        if (!assembled && ticks >= 120 && ticks % 20 == 0) {
            if (STATIONS.stream().anyMatch(station -> station.getStation() == null)) { return; }
            STATIONS.forEach(station -> station.updateName(STATION_NAMES.get(station.getBlockPos())));
            // Protect the common fork: wait before entering it when the terminal branch is occupied.
            for (int z : new int[] {478, 482}) {
                var signal = (com.simibubi.create.content.trains.signal.SignalBlockEntity)level.getBlockEntity(new BlockPos(1600, Y, z));
                var boundary = signal.getSignal();
                if (boundary == null) { return; }
                if (boundary.getTypeFor(signal.getBlockPos()) == com.simibubi.create.content.trains.signal.SignalBlock.SignalType.ENTRY_SIGNAL) {
                    boundary.cycleSignalType(signal.getBlockPos());
                }
            }
            electrify(level);
            for (int lane = 0; lane < 4; lane++) { assemble(level, lane); }
            assembled = true;
        }
        if (assembled && ticks >= 200) {
            int paths = 0;
            for (Train train : TRAINS) {
                for (StationBlockEntity station : STATIONS) {
                    if (!STATION_NAMES.get(station.getBlockPos()).endsWith(" EAST")) { continue; }
                    if (train.navigation.findPathTo(station.getStation(), Double.MAX_VALUE) == null) {
                        throw new IllegalStateException("Missing native route: " + train.name.getString() + " -> " + station.getStation().name);
                    }
                    paths++;
                }
            }
            LoggerFactory.getLogger(LongDistanceRailwayWorld.class).info("LONG RAIL WORLD ROUTES VERIFIED: {} native outbound paths from all four depot trains to the five passenger stations", paths);
            Create.RAILWAYS.markTracksDirty();
            level.getServer().saveEverything(false, true, true);
            ready = true;
            LoggerFactory.getLogger(LongDistanceRailwayWorld.class).info("LONG RAIL WORLD READY: four assembled trains parked at depot, double-track electric trunk and single-track unpowered branch");
        }
    }
}
