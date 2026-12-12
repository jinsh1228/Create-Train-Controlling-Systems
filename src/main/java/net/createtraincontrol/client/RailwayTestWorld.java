package net.createtraincontrol.client;

import net.createtraincontrol.registry.CTBlocks;
import net.createtraincontrol.registry.CTWires;

import java.util.ArrayList;
import java.util.List;
import com.george_vi.electroenergetics.CEEWireTypes;
import com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.slf4j.LoggerFactory;

/** Creates the distributable save only when the explicit railwayWorld development flag is set. */
public final class RailwayTestWorld {
    private static final boolean CAPACITY = Boolean.getBoolean("createtraincontrol.capacityCheck");
    private static final int LEFT = CAPACITY ? -512 : -240;
    private static final int FAR_STATION = CAPACITY ? -488 : -216;
    private static final int FAR_FEED = CAPACITY ? -496 : -208;
    private static final String[] NAMES = {"Diesel", "GTO", "IGBT", "SiC"};
    private static final List<Train> TRAINS = new ArrayList<>();
    private static final boolean[] VISITED_FAR = new boolean[4];
    private static final boolean[] RETURNED = new boolean[4];
    private static int ticks;
    private static boolean built;
    private static boolean complete;
    private static boolean assembled;

    private RailwayTestWorld() { }

    private static Block cee(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", id));
    }

    private static void command(ServerLevel level, String command) {
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withSuppressedOutput(), command);
    }

    public static void build(ServerLevel level) {
        if (Boolean.getBoolean("createtraincontrol.longRailwayWorld")) { LongDistanceRailwayWorld.build(level); return; }
        command(level, "gamerule doDaylightCycle false");
        command(level, "gamerule doWeatherCycle false");
        command(level, "gamerule doMobSpawning false");
        command(level, "weather clear");
        command(level, "setworldspawn 12 -59 -8");
        command(level, CAPACITY ? "forceload add -528 -16 31 63" : "forceload add -256 -16 31 63");
        for (int lane = 0; lane < 4; lane++) {
            int z = lane * 16;
            for (int x = LEFT; x <= 24; x++) {
                level.setBlock(new BlockPos(x, -61, z), Blocks.POLISHED_ANDESITE.defaultBlockState(), 3);
                level.setBlock(new BlockPos(x, -60, z), AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO), 3);
                for (int side : new int[] {-3, 3}) {
                    level.setBlock(new BlockPos(x, -61, z + side), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
                }
            }
            for (int x : new int[] {0, FAR_STATION}) {
                station(level, new BlockPos(x, -60, z + 3), new BlockPos(x, -60, z), true);
                sign(level, new BlockPos(x + 2, -60, z + 3), NAMES[lane] + (x == 0 ? " HOME" : " FAR"), "直線往復試験", CAPACITY ? "512 m feeder test" : "240 m test track", "Create station");
            }
            if (lane > 0) {
                for (int x = LEFT; x <= 16; x += 16) {
                    for (int y = -60; y <= -55; y++) {
                        level.setBlock(new BlockPos(x, y, z - 3), AllBlocks.METAL_GIRDER.getDefaultState(), 3);
                    }
                    for (int dz = -2; dz <= 0; dz++) {
                        level.setBlock(new BlockPos(x, -55, z + dz), AllBlocks.METAL_GIRDER.getDefaultState(), 3);
                    }
                    level.setBlock(new BlockPos(x, -54, z), cee("catenary_holder").defaultBlockState(), 3);
                }
                source(level, new BlockPos(FAR_FEED, -60, z + 6));
                sign(level, new BlockPos(FAR_FEED + 2, -60, z + 6), lane == 2 ? "共通給電 DC 3000V" : "増設用 DC 3000V",
                    lane == 2 ? "3線共通の遠方電源" : "正極は未接続", lane == 2 ? "Far end supply" : "Connect + to wire", "Return is grounded");
            }
        }
        for (int x = 10; x <= 23; x++) {
            for (int z = -10; z <= 54; z++) {
                level.setBlock(new BlockPos(x, -61, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
            }
        }
        source(level, new BlockPos(20, -60, 32));
        sign(level, new BlockPos(22, -60, 32), "共通給電 DC 3000V", "3線共通の電源", "Creative test source", "0: return / 1: +");
        sign(level, new BlockPos(12, -60, -8), CAPACITY ? "CFS RAILWAY 0.16" : "CFS RAILWAY 0.13", "4本の独立試験線", "Diesel / GTO", "IGBT / SiC");
        sign(level, new BlockPos(15, -60, -8), "運転手を右クリック", "時刻表を再開", "See worlds/README", "for test procedures");
        sign(level, new BlockPos(18, -60, -8), "電車は架線が必要", "燃料切れも試験可", "No onboard battery", "No creative motor");
        command(level, "tp @a 12 -59 -8 110 12");
        for (String item : List.of("create:wrench", "create:super_glue", "create:goggles", CAPACITY ? "create_train_controlling_systems:high_capacity_wire_spool" : "electroenergetics:copper_wire_spool",
            "create_train_controlling_systems:underfloor_gto_vvvf", "create_train_controlling_systems:underfloor_igbt_vvvf", "create_train_controlling_systems:underfloor_sic_vvvf")) {
            command(level, "give @a " + item);
        }
        if (Boolean.getBoolean("createtraincontrol.cabCheck")) {
            command(level, "give @a create_train_controlling_systems:underfloor_accumulator");
            command(level, "give @a create_train_controlling_systems:train_monitor");
        }
        if (CAPACITY) {
            for (int i = 0; i < 2; i++) {
                var pos = new BlockPos(12 + i * 3, -60, -5);
                level.setBlock(pos, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), 3);
                var unit = (UnderfloorBlockEntity)level.getBlockEntity(pos);
                unit.soundProfile(i == 0 ? net.createtraincontrol.train.sound.VvvfVariants.TOYO_2100 : net.createtraincontrol.train.sound.VvvfVariants.MITSUBISHI_E233);
                unit.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
                unit.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
            }
        }
        built = true;
    }

    private static void station(ServerLevel level, BlockPos pos, BlockPos target, boolean positive) {
        level.setBlock(pos, AllBlocks.TRACK_STATION.getDefaultState(), 3);
        var station = (StationBlockEntity)level.getBlockEntity(pos);
        var tag = new CompoundTag();
        tag.put("TargetTrack", NbtUtils.writeBlockPos(target.subtract(pos)));
        tag.putBoolean("TargetDirection", positive);
        tag.putBoolean("Ortho", true);
        station.edgePoint.read(tag, level.registryAccess(), false);
        station.setChanged();
        station.sendData();
    }

    private static StationBlockEntity station(ServerLevel level, int lane, boolean home) {
        return (StationBlockEntity)level.getBlockEntity(new BlockPos(home ? 0 : FAR_STATION, -60, lane * 16 + 3));
    }

    private static void source(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, cee("creative_battery").defaultBlockState(), 3);
        level.setBlock(pos.east().below(), Blocks.DIRT.defaultBlockState(), 3);
        level.setBlock(pos.east(), cee("ground_rod").defaultBlockState(), 3);
    }

    private static void sign(ServerLevel level, BlockPos pos, String... lines) {
        level.setBlock(pos, Blocks.OAK_SIGN.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, 4), 3);
        if (level.getBlockEntity(pos) instanceof SignBlockEntity sign) {
            var text = sign.getFrontText();
            for (int i = 0; i < Math.min(4, lines.length); i++) {
                text = text.setMessage(i, Component.literal(lines[i]));
            }
            sign.setText(text, true);
            sign.setChanged();
        }
    }

    private static void wireSource(ServerLevel level, BlockPos pos) {
        net.createtraincontrol.train.CeeVoltageSettings.set(level, pos, 3000);
        var wires = InfrastructureSavedData.load(level);
        wires.connect(new InWorldNode(0, pos), new InWorldNode(0, pos.east()), CAPACITY ? CTWires.HIGH_CAPACITY.get() : CEEWireTypes.IRON_BUS.get());
    }

    private static void electrify(ServerLevel level) {
        var wires = InfrastructureSavedData.load(level);
        var source = new BlockPos(20, -60, 32);
        wireSource(level, source);
        for (int lane = 1; lane <= 3; lane++) {
            int z = lane * 16;
            wireSource(level, new BlockPos(FAR_FEED, -60, z + 6));
            for (int x = LEFT; x < 16; x += 16) {
                if (CAPACITY) {
                    net.createtraincontrol.train.HighCapacityCatenary.connect(wires, new BlockPos(x, -54, z), new BlockPos(x + 16, -54, z));
                } else {
                    wires.connectCatenary(new BlockPos(x, -54, z), new BlockPos(x + 16, -54, z));
                }
            }
        }
        var feeder = new BlockPos(16, -54, 32);
        wires.connect(new InWorldNode(1, source), new InWorldNode(0, feeder), CAPACITY ? CTWires.HIGH_CAPACITY.get() : CEEWireTypes.IRON_BUS.get());
        for (int z : new int[] {16, 48}) {
            wires.connect(new InWorldNode(0, feeder), new InWorldNode(0, new BlockPos(16, -54, z)), CAPACITY ? CTWires.HIGH_CAPACITY.get() : CEEWireTypes.IRON_BUS.get());
        }
        var farFeeder = new BlockPos(FAR_FEED, -54, 32);
        wires.connect(new InWorldNode(1, new BlockPos(FAR_FEED, -60, 38)), new InWorldNode(0, farFeeder), CAPACITY ? CTWires.HIGH_CAPACITY.get() : CEEWireTypes.IRON_BUS.get());
        for (int z : new int[] {16, 48}) {
            wires.connect(new InWorldNode(0, farFeeder), new InWorldNode(0, new BlockPos(FAR_FEED, -54, z)), CAPACITY ? CTWires.HIGH_CAPACITY.get() : CEEWireTypes.IRON_BUS.get());
        }
    }

    /**
     * Station list for -PlcdCheckScreen: the lane's two Create stations with readings and English names, so a screen that
     * cycles Japanese, hiragana and English shows each in turn on the test train.
     */
    private static String lcdCheckStations(int lane) {
        String[] kana = {"でぃーぜる", "じーてぃーおー", "あいじーびーてぃー", "しっく"};
        String name = NAMES[lane];
        return "{\"line\":{\"letter\":\"A\"},\"stations\":["
                + "{\"name\":\"" + name + " HOME\",\"kana\":\"" + kana[lane] + "ほーむ\",\"en\":\"" + name + " Home\",\"number\":1},"
                + "{\"name\":\"" + name + " FAR\",\"kana\":\"" + kana[lane] + "ふぁー\",\"en\":\"" + name + " Far\",\"number\":2}]}";
    }

    private static void assemble(ServerLevel level, int lane) {
        int z = lane * 16;
        var station = station(level, lane, true);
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
        if (CAPACITY && lane == 2) {
            equipment.soundProfile(net.createtraincontrol.train.sound.VvvfVariants.TOYO_2100);
        }
        if (lane == 0) {
            var tankPos = new BlockPos(4, -59, z);
            level.setBlock(tankPos, CTBlocks.UNDERFLOOR_TANK.get().defaultBlockState(), 3);
            var tank = (UnderfloorBlockEntity)level.getBlockEntity(tankPos);
            tank.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
            tank.tank().fill(new FluidStack(BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "diesel")), 16_000), IFluidHandler.FluidAction.EXECUTE);
        } else {
            for (int x : new int[] {4, 5}) {
                level.setBlock(new BlockPos(x, -59, z), cee("red_electric_motor").defaultBlockState(), 3);
            }
            level.setBlock(new BlockPos(4, -58, z), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            level.setBlock(new BlockPos(4, -57, z), cee("pantograph").defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), 3);
        }
        if (Boolean.getBoolean("createtraincontrol.cabCheck")) {
            for (int x : new int[] {3, 4}) {
                var batteryPos = new BlockPos(x, -59, z + 1);
                level.setBlock(batteryPos, CTBlocks.UNDERFLOOR_BATTERY.get().defaultBlockState(), 3);
                var battery = (UnderfloorBlockEntity)level.getBlockEntity(batteryPos);
                battery.setMaterial((x == 4 ? Blocks.GLASS : Blocks.OAK_PLANKS).defaultBlockState());
                battery.setConsumedItem((x == 4 ? Blocks.GLASS : Blocks.OAK_PLANKS).asItem().getDefaultInstance());
                battery.restoreBattery(.75);
            }
        }
        if (CAPACITY || Boolean.getBoolean("createtraincontrol.cabCheck")) {
            level.setBlock(new BlockPos(5, -58, z - 1), CTBlocks.TRAIN_MONITOR.get().defaultBlockState(), 3);
            level.setBlock(new BlockPos(0, -60, z + 4), CTBlocks.TRAIN_MONITOR.get().defaultBlockState()
                .setValue(net.createtraincontrol.block.TrainMonitorBlock.FACING, Direction.SOUTH), 3);
        }
        if (Boolean.getBoolean("createtraincontrol.lcdCheck")) {
            // Only for LcdClientCheck: the distributable world is unchanged.
            BlockPos lcdPos = new BlockPos(3, -58, z - 1);
            level.setBlock(lcdPos, CTBlocks.TRAIN_LCD.get().defaultBlockState(), 3);
            String screen = System.getProperty("createtraincontrol.lcdCheck.screen");
            if (screen != null && level.getBlockEntity(lcdPos) instanceof net.createtraincontrol.lcd.block.LcdBlockEntity lcd) {
                lcd.setContent(new net.createfrontier.screen.DisplayContent(screen, lcdCheckStations(lane)));
            }
        }
        var conductor = AllBlocks.BLAZE_BURNER.getDefaultState().setValue(BlazeBurnerBlock.HEAT_LEVEL, BlazeBurnerBlock.HeatLevel.SMOULDERING);
        level.setBlock(new BlockPos(2, -58, z), conductor, 3);
        level.setBlock(new BlockPos(1, -58, z), AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), 3);
        level.setBlock(new BlockPos(6, -58, z), conductor, 3);
        level.setBlock(new BlockPos(7, -58, z), AllBlocks.TRAIN_CONTROLS.getDefaultState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST), 3);
        var glue = new SuperGlueEntity(level, SuperGlueEntity.span(new BlockPos(1, -59, z - 1), new BlockPos(7, -57, z + 1)));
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
        // Assembly extends east of HOME; its arriving direction must face east for the return trip.
        var homePoint = station.getStation();
        var edge = train.graph.getConnectionsFrom(train.graph.locateNode(homePoint.edgeLocation.getFirst()))
            .get(train.graph.locateNode(homePoint.edgeLocation.getSecond()));
        homePoint.setLocation(homePoint.edgeLocation.swap(), edge.getLength() - homePoint.position);
        var homeTarget = new CompoundTag();
        station.edgePoint.write(homeTarget, level.registryAccess(), false);
        homeTarget.putBoolean("TargetDirection", false);
        station.edgePoint.read(homeTarget, level.registryAccess(), false);
        station.setChanged();
        station.sendData();
        Create.RAILWAYS.sync.pointAdded(train.graph, homePoint);
        var far = new DestinationInstruction();
        far.getData().putString("Text", NAMES[lane] + " FAR");
        var home = new DestinationInstruction();
        home.getData().putString("Text", NAMES[lane] + " HOME");
        train.runtime.setSchedule(new Schedule(List.of(new ScheduleEntry(far, List.of(List.of(new ScheduledDelay()))),
            new ScheduleEntry(home, List.of(List.of(new ScheduledDelay())))), true, 0), false);
        if (Boolean.getBoolean("createtraincontrol.cabCheck")) {
            train.runtime.paused = true;
        }
        TRAINS.add(train);
        glue.discard();
    }

    public static void tick(ServerLevel level) {
        if (Boolean.getBoolean("createtraincontrol.longRailwayWorld")) { LongDistanceRailwayWorld.tick(level); return; }
        if (!built || complete) {
            return;
        }
        ticks++;
        if (!assembled && ticks >= 100 && ticks % 20 == 0) {
            for (int lane = 0; lane < 4; lane++) {
                if (station(level, lane, true).getStation() == null || station(level, lane, false).getStation() == null) {
                    LoggerFactory.getLogger(RailwayTestWorld.class).info("RAIL WORLD waiting for native track propagation: lane {}, tick {}", lane, ticks);
                    return;
                }
            }
            for (int lane = 0; lane < 4; lane++) {
                for (boolean home : new boolean[] {true, false}) {
                    var station = station(level, lane, home);
                    if (station.getStation() == null) {
                        throw new IllegalStateException("Missing track graph or native station: " + lane + "/" + home);
                    }
                    station.updateName(NAMES[lane] + (home ? " HOME" : " FAR"));
                }
            }
            electrify(level);
            assembled = true;
            for (int lane = 0; lane < 4; lane++) {
                assemble(level, lane);
            }
        }
        if (ticks > 100 && assembled) {
            for (int lane = 0; lane < TRAINS.size(); lane++) {
                var train = TRAINS.get(lane);
                var state = TrainTraction.state(train);
                VISITED_FAR[lane] |= train.getCurrentStation() == station(level, lane, false).getStation();
                if (VISITED_FAR[lane] && train.getCurrentStation() == station(level, lane, true).getStation()) {
                    train.runtime.paused = true;
                    RETURNED[lane] = true;
                }
                if (ticks % 100 == 0) {
                    LoggerFactory.getLogger(RailwayTestWorld.class).info("RAIL WORLD {}: speed={}, voltage={}, input={}, far={}, returned={}, navigation={}, runtime={}",
                        NAMES[lane], train.speed, state == null ? -1 : state.voltage, state == null ? -1 : state.electricalWatts,
                        VISITED_FAR[lane], RETURNED[lane], train.navigation.distanceToDestination, train.runtime.state);
                }
            }
            if (TRAINS.size() == 4 && RETURNED[0] && RETURNED[1] && RETURNED[2] && RETURNED[3]) {
                complete = true;
                Create.RAILWAYS.markTracksDirty();
                level.getServer().saveEverything(false, true, true);
                LoggerFactory.getLogger(RailwayTestWorld.class).info("RAIL WORLD READY: all four native trains completed a powered round trip and are parked with paused schedules");
            }
        }
    }
}
