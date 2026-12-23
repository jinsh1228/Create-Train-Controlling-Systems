package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonObject;
import com.george_vi.electroenergetics.CEEWireTypes;
import com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.george_vi.electroenergetics.foundation.device.ElectricalDeviceBlock;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNodeConnection;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.george_vi.electroenergetics.simulation.infrastructure.WireData;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraphHelper;
import com.simibubi.create.content.trains.graph.TrackGraphLocation;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload.Status;
import net.createtraincontrol.gametest.TrainTractionGameTests;
import net.createtraincontrol.train.MonorailPower;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MonorailGameTests {
    @GameTest(template = "test_monorail", timeoutTicks = 130)
    public static void contactUsesLiveMonorailCircuitEvenWithoutTrains(GameTestHelper h) {
        if (net.createtraincontrol.registry.CTBlocks.MONORAIL_FEED == null) {
            h.succeed(); // only with Create: Steam 'n' Rails (-PwithSteamNRails)
            return;
        }
        var level = h.getLevel();
        var regular = block("railways", "track_monorail").defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO);
        var feed = new BlockPos(5, 3, 5);
        var source = h.absolutePos(new BlockPos(4, 2, 1));
        for (int x = 2; x <= 22; x++) {
            h.setBlock(new BlockPos(x, 3, 5), regular);
            h.setBlock(new BlockPos(x, 3, 8), regular);
        }
        h.setBlock(feed, CTBlocks.MONORAIL_FEED.get().defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO));
        level.setBlockAndUpdate(source, block("electroenergetics", "creative_battery").defaultBlockState());
        var onRail = h.spawn(EntityType.PIG, new BlockPos(12, 4, 5));
        var belowRail = h.spawn(EntityType.PIG, new BlockPos(13, 2, 5));
        var isolated = h.spawn(EntityType.PIG, new BlockPos(12, 4, 8));
        var nextToRail = h.spawn(EntityType.PIG, new BlockPos(12, 3, 6));
        for (var pig : List.of(onRail, belowRail, isolated, nextToRail)) {
            pig.setNoAi(true);
            pig.setNoGravity(true);
            pig.noPhysics = true;
            pig.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(20);
            pig.setHealth(20);
        }
        var railTop = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(12, 4, 5)));
        var railBottom = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(13, 3, 5)));
        onRail.setPos(railTop);
        belowRail.setPos(railBottom.add(0, -belowRail.getBbHeight(), 0));
        isolated.setPos(Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(12, 4, 8))));
        nextToRail.setPos(railTop.add(0, -.7, 1.1));
        h.runAfterDelay(20, () -> {
            h.assertTrue(onRail.getHealth() == 20 && belowRail.getHealth() == 20, "Unpowered beams do no damage");
            var battery = DevicesSavedData.load(level).getDevice(source, CreativeBatteryDevice.class);
            battery.voltage = 300;
            battery.acFrequency = 0;
            connect(InfrastructureSavedData.load(level), source, h.absolutePos(feed), 2);
        });
        h.runAfterDelay(28, () -> {
            h.assertTrue(Math.abs(onRail.getHealth() - 14) < .1 && Math.abs(belowRail.getHealth() - 14) < .1,
                "An ordinary connected beam shocks entities contacting either face at 300 V");
            h.assertTrue(isolated.getHealth() == 20 && nextToRail.getHealth() == 20,
                "An isolated parallel beam and the space beside a live beam remain safe");
            var battery = DevicesSavedData.load(level).getDevice(source, CreativeBatteryDevice.class);
            battery.voltage = 1500;
        });
        h.runAfterDelay(38, () -> {
            h.assertFalse(onRail.isAlive() || belowRail.isAlive(), "1500 V kills on either face");
            h.setBlock(feed, Blocks.AIR);
            isolated.setPos(railTop);
        });
        h.runAfterDelay(58, () -> {
            h.assertTrue(isolated.getHealth() == 20, "Removing the feeder leaves the previously live beam safe");
            h.succeed();
        });
    }

    @GameTest(template = "test_monorail", timeoutTicks = 180)
    public static void nativeMonorailStationsAndBothElectricalFaces(GameTestHelper helper) {
        if (net.createtraincontrol.registry.CTBlocks.MONORAIL_FEED == null) {
            helper.succeed(); // only with Create: Steam 'n' Rails (-PwithSteamNRails)
            return;
        }
        Block regular = block("railways", "track_monorail");
        Block feeder = CTBlocks.MONORAIL_FEED.get();
        BlockPos feederBlock = new BlockPos(5, 2, 5);
        BlockPos feederPos = helper.absolutePos(feederBlock);
        BlockPos source = helper.absolutePos(new BlockPos(4, 1, 8));
        for (int x = 2; x <= 22; x++) {
            helper.setBlock(new BlockPos(x, 2, 5), (x == 5 ? feeder : regular).defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO));
        }
        var level = helper.getLevel();
        level.setBlockAndUpdate(source, block("electroenergetics", "creative_battery").defaultBlockState());
        var wireData = InfrastructureSavedData.load(level);
        var bogey = (AbstractBogeyBlock<?>) block("railways", "mono_bogey");
        var motor = block("electroenergetics", "red_electric_motor").defaultBlockState();
        var gear = CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState();
        var standing = TrainTractionGameTests.rigWithBogey(helper, 1, () -> new CarriageBogey(bogey, false, new CompoundTag()), gear, motor);
        var hanging = TrainTractionGameTests.rigWithBogey(helper, 1, () -> new CarriageBogey(bogey, true, new CompoundTag()), gear, motor);
        var trains = List.of(standing, hanging);
        helper.runAfterDelay(18, () -> {
            helper.assertTrue(level.getRecipeManager().byKey(CreateTrainControl.location("monorail_feed")).isPresent(),
                "The optional survival recipe is loaded with Steam 'n' Rails");
            var nodeBlock = (ElectricalDeviceBlock<?>) feeder;
            var feedState = level.getBlockState(feederPos);
            var nodes = nodeBlock.getNodePositions(level, feederPos, feedState);
            helper.assertTrue(nodes.size() == 4 && nodes.get(0).y == 1 && nodes.get(2).y == 0
                    && Math.abs(nodes.get(0).x - nodes.get(1).x) > .3,
                "The east-west beam exposes separate supply and return on each face");
            for (int id = 0; id < 4; id++) {
                var click = Vec3.atLowerCornerOf(feederPos).add(nodes.get(id));
                helper.assertTrue(new InWorldNode(id, feederPos).equals(InWorldNode.closestNode(level, click, .22f, feederPos)),
                    "CEE hits exactly the chosen pad on either face");
            }
            var a = station(helper, 6, "Monorail A");
            var b = station(helper, 14, "Monorail B");
            var c = station(helper, 19, "Monorail C");
            var section = new DispatchTracks.Section(UUID.randomUUID(), a.id, c.id, DispatchTracks.Mode.DOUBLE, null, true, Map.of(), List.of());
            var candidates = DispatchTrackRoute.find(section, Map.of(a.id, a, b.id, b, c.id, c), level.dimension().location().toString());
            helper.assertTrue(candidates.size() == 2 && candidates.getFirst().to().equals(b.id) && candidates.getLast().to().equals(c.id),
                "Physical route registration discovers the intermediate station on ordinary monorail beams");
            var owner = UUID.randomUUID();
            var player = FakePlayerFactory.get(level, new GameProfile(owner, "MonorailDispatcher"));
            var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), feederPos);
            line.route = UUID.randomUUID();
            var lines = new DispatchData();
            lines.lines.put(line.computer, line);
            var plans = new DispatchPlans();
            var edit = new JsonObject();
            edit.add("track", section.json());
            try {
                helper.assertTrue(plans.edit(line, player, 0, "track_save", edit) == Status.SAVED, "The dispatch editor saves a monorail route");
                DispatchTracks.refresh(lines, plans, level.getGameTime());
                var diagram = DispatchTracks.diagram(line, List.of());
                helper.assertTrue(diagram.stations().size() == 3 && !diagram.segments().isEmpty(),
                    "The traffic monitor draws all three monorail stations on the saved route");
            } finally {
                DispatchTracks.invalidate();
                DispatchTracks.refresh(DispatchData.get(level.getServer()), DispatchPlans.get(level.getServer()), level.getGameTime());
            }
            for (int index = 0; index < trains.size(); index++) {
                var train = trains.get(index).train();
                var on = position(helper, 8 + 8 * index);
                var edge = on.graph.getConnection(on.edge.map(on.graph::locateNode));
                helper.assertTrue(MonorailPower.isMonorail(edge), "The normal and feed tracks use the same native gauge");
                train.graph = on.graph;
                var car = train.carriages.getFirst();
                for (var point : List.of(car.getLeadingPoint(), car.getTrailingPoint())) {
                    point.edge = edge;
                    point.node1 = edge.node1;
                    point.node2 = edge.node2;
                    point.position = on.position;
                }
                car.presentConductors = net.createmod.catnip.data.Couple.create(true, true);
                TrainTraction.update(level, train);
                Create.RAILWAYS.trains.put(train.id, train);
            }
            var battery = DevicesSavedData.load(level).getDevice(source, CreativeBatteryDevice.class);
            battery.voltage = 3000;
            battery.acFrequency = 0;
            connect(wireData, source, feederPos, 0);
        });
        helper.runAfterDelay(48, () -> {
            checkPowered(helper, trains);
            disconnect(wireData, source, feederPos, 0);
            connect(wireData, source, feederPos, 2);
        });
        helper.runAfterDelay(78, () -> {
            checkPowered(helper, trains);
            wireData.removeConnectionNoDrops(new InWorldNodeConnection(new InWorldNode(0, source), new InWorldNode(3, feederPos)));
        });
        helper.runAfterDelay(103, () -> {
            checkUnpowered(helper, trains, "A disconnected return circuit cannot supply either train");
            disconnect(wireData, source, feederPos, 2);
            connect(wireData, source, feederPos, 2);
        });
        helper.runAfterDelay(128, () -> {
            checkPowered(helper, trains);
            helper.setBlock(feederBlock, Blocks.AIR);
        });
        helper.runAfterDelay(154, () -> {
            try {
                checkUnpowered(helper, trains, "Removing the feeder stops traction when there is no onboard battery");
                helper.assertFalse(wireData.hasNode(new InWorldNode(0, feederPos)), "Breaking the feed track removes its CEE connections");
                helper.succeed();
            } finally {
                for (var rig : trains) {
                    Create.RAILWAYS.trains.remove(rig.train().id);
                    TrainTraction.invalidate(rig.train());
                }
            }
        });
    }

    private static TrackGraphLocation position(GameTestHelper helper, int x) {
        var point = TrackGraphHelper.getGraphLocationAt(helper.getLevel(), helper.absolutePos(new BlockPos(x, 2, 5)),
            Direction.AxisDirection.NEGATIVE, TrackShape.XO.getAxes().getFirst());
        helper.assertTrue(point != null, "The placed rail must belong to Create's real track graph");
        return point;
    }

    private static GlobalStation station(GameTestHelper helper, int x, String name) {
        var position = position(helper, x);
        var edge = position.graph.getConnection(position.edge.map(position.graph::locateNode));
        var station = EdgePointType.STATION.create();
        station.setId(UUID.randomUUID());
        var forward = edge.node1.getLocation().getLocation().x < edge.node2.getLocation().getLocation().x;
        station.setLocation(forward ? position.edge : position.edge.swap(), forward ? position.position : edge.getLength() - position.position);
        station.blockEntityPos = helper.absolutePos(new BlockPos(x, 2, 6));
        station.blockEntityDimension = helper.getLevel().dimension();
        station.name = name;
        position.graph.addPoint(EdgePointType.STATION, station);
        return station;
    }

    private static Block block(String namespace, String path) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(namespace, path));
    }

    private static void connect(InfrastructureSavedData wires, BlockPos source, BlockPos feeder, int offset) {
        for (int id = 0; id < 2; id++) {
            wires.connect(new InWorldNode(1 - id, source), new InWorldNode(offset + id, feeder),
                WireData.ofLength(CEEWireTypes.HEAVILY_INSULATED.get(), source.distManhattan(feeder)));
        }
    }

    private static void disconnect(InfrastructureSavedData wires, BlockPos source, BlockPos feeder, int offset) {
        for (int id = 0; id < 2; id++) {
            wires.removeConnectionNoDrops(new InWorldNodeConnection(new InWorldNode(1 - id, source), new InWorldNode(offset + id, feeder)));
        }
    }

    private static void checkPowered(GameTestHelper helper, List<TrainTractionGameTests.Rig> trains) {
        for (var rig : trains) {
            var state = TrainTraction.state(rig.train());
            helper.assertTrue(state.voltage > 2800 && state.voltage < 3000 && state.electricalWatts > 1000 && rig.train().maxSpeed() > 0,
                "A train draws from the rail without a pantograph at " + state.voltage + " V / " + state.electricalWatts + " W");
        }
    }

    private static void checkUnpowered(GameTestHelper helper, List<TrainTractionGameTests.Rig> trains, String message) {
        for (var rig : trains) {
            var state = TrainTraction.state(rig.train());
            helper.assertTrue(state == null || state.voltage < 1 && state.maximumSpeed == 0, message);
        }
    }
}
