package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.george_vi.electroenergetics.CEEWireTypes;
import com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice;
import com.george_vi.electroenergetics.content.transmission_distribution.transformer.TransformerCoreDevice;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.george_vi.electroenergetics.events.AddToElectricGraphEvent;
import com.george_vi.electroenergetics.foundation.nodes.AttachedNode;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNodeConnection;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.george_vi.electroenergetics.simulation.electrical_properties.ElectricalProperties;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.george_vi.electroenergetics.simulation.infrastructure.WireData;
import com.simibubi.create.Create;
import net.createtraincontrol.train.TrainTraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class SubstationGameTests {
    @GameTest(template = "test_substations", timeoutTicks = 340)
    public static void distributedNativeDcSubstationsRecoverVoltageWithoutFreeEnergy(GameTestHelper h) {
        var level = h.getLevel();
        var template = level.getStructureManager().getOrCreate(CreateTrainControl.location("traction_substation"));
        var offsets = List.of(new BlockPos(0, 1, 4), new BlockPos(14, 1, 4));
        for (BlockPos offset : offsets) {
            template.placeInWorld(level, h.absolutePos(offset), h.absolutePos(offset), new StructurePlaceSettings(), level.random, 3);
        }
        BlockPos sourcePos = h.absolutePos(new BlockPos(11, 2, 1));
        level.setBlockAndUpdate(sourcePos, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery")).defaultBlockState());
        var rigs = new ArrayList<TrainTractionGameTests.Rig>();
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor")).defaultBlockState();
        for (int i = 0; i < 4; i++) {
            var rig = TrainTractionGameTests.rig(h, 1, CTBlocks.UNDERFLOOR_IGBT.get().defaultBlockState(), motor);
            TrainTractionGameTests.body(rig, 0, Blocks.IRON_BLOCK.defaultBlockState(), 200);
            TrainTraction.update(level, rig.train());
            Create.RAILWAYS.trains.put(rig.train().id, rig.train());
            rigs.add(rig);
        }
        var probe = new Collector(h, rigs, h.absolutePos(offsets.getLast().offset(7, 2, 2)), h.absolutePos(offsets.getFirst().offset(7, 2, 2)));
        NeoForge.EVENT_BUS.register(probe);
        BlockPos primaryA = h.absolutePos(offsets.getFirst().offset(4, 1, 4));
        BlockPos primaryB = h.absolutePos(offsets.getLast().offset(4, 1, 4));
        var wires = InfrastructureSavedData.load(level);
        double[] before = new double[2];
        h.runAfterDelay(30, () -> {
            try {
                var source = DevicesSavedData.load(level).getDevice(sourcePos, CreativeBatteryDevice.class);
                source.voltage = 12000;
                source.acFrequency = 0;
                connect(wires, sourcePos, primaryA);
                var from = new InWorldNode(0, h.absolutePos(offsets.getFirst().offset(7, 2, 2)));
                h.assertTrue(wires.isConnected(new InWorldNode(0, h.absolutePos(offsets.getFirst().offset(4, 1, 5))), from),
                    "The delivered schematic restores its native CEE feed wire, rather than a test-only transformer connection");
                var device = DevicesSavedData.load(level).getDevice(primaryA, TransformerCoreDevice.class);
                h.assertTrue(device.ratio == 4, "The schematic restores the native 40:10 winding settings");
            } catch (RuntimeException | Error failure) { probe.close(); throw failure; }
        });
        h.runAfterDelay(90, () -> {
            try {
                before[0] = TrainTraction.state(rigs.getFirst().train()).voltage;
                before[1] = rigs.getFirst().train().maxSpeed();
                h.assertTrue(before[0] > 1000 && before[0] < 2800, "A distant station sags under four real train loads: " + before[0]);
                connect(wires, sourcePos, primaryB);
            } catch (RuntimeException | Error failure) { probe.close(); throw failure; }
        });
        h.runAfterDelay(155, () -> {
            try {
                double recovered = TrainTraction.state(rigs.getFirst().train()).voltage;
                h.assertTrue(recovered > before[0] + 100 && rigs.getFirst().train().maxSpeed() > before[1],
                    "A nearby, powered substation recovers measured voltage and native maximum speed: " + before[0] + " -> " + recovered);
                double feed = 0;
                double load = 0;
                for (BlockPos primary : List.of(primaryA, primaryB)) {
                    var device = DevicesSavedData.load(level).getDevice(primary, TransformerCoreDevice.class);
                    feed += Math.abs(device.transformerData.feed);
                    load += Math.abs(device.transformerData.load);
                    h.assertTrue(device.heatDissipation > 500_000 && device.temp < 31000, "The real oil-filled, radiator-cooled transformer remains within its native limits");
                    h.assertTrue(Math.abs(device.transformerData.feed) > 1000, "Both stations draw from the high-voltage source");
                }
                h.assertTrue(feed >= load * .99 && feed < load * 1.3, "The native circuit accounts for input power and transformer losses: " + feed + " / " + load);
                org.slf4j.LoggerFactory.getLogger(SubstationGameTests.class).info("SUBSTATIONS: 1 distant {} V / {} km/h -> 2 feeds {} V / {} km/h; input {} W, output {} W",
                    before[0], before[1] * 72, recovered, rigs.getFirst().train().maxSpeed() * 72, feed, load);
                disconnect(wires, sourcePos, primaryB);
            } catch (RuntimeException | Error failure) { probe.close(); throw failure; }
        });
        h.runAfterDelay(215, () -> {
            try {
                h.assertTrue(Math.abs(TrainTraction.state(rigs.getFirst().train()).voltage - before[0]) < 5,
                    "An unpowered nearby substation cannot sustain the recovered voltage: " + before[0] + " -> " + TrainTraction.state(rigs.getFirst().train()).voltage);
                disconnect(wires, sourcePos, primaryA);
            } catch (RuntimeException | Error failure) { probe.close(); throw failure; }
        });
        h.runAfterDelay(275, () -> {
            try {
                h.assertTrue(TrainTraction.state(rigs.getFirst().train()).voltage < 1 && !TrainTraction.supplied(rigs.getFirst().train())
                        && !TrainTraction.managed(rigs.getFirst().train()),
                    "Passive transformers cannot power a train after all incoming feeds are disconnected, and Create runs it then");
                connect(wires, sourcePos, primaryB);
            } catch (RuntimeException | Error failure) { probe.close(); throw failure; }
        });
        h.runAfterDelay(325, () -> {
            try {
                h.assertTrue(TrainTraction.state(rigs.getFirst().train()).voltage > 1900 && rigs.getFirst().train().maxSpeed() > 0,
                    "Restoring a real incoming supply restarts electrical traction");
                h.succeed();
            } finally { probe.close(); }
        });
    }

    private static void connect(InfrastructureSavedData wires, BlockPos source, BlockPos primary) {
        for (int n = 0; n < 2; n++)
            wires.connect(new InWorldNode(n, source), new InWorldNode(n, primary), WireData.ofLength(CEEWireTypes.HEAVILY_INSULATED.get(), source.distManhattan(primary)));
    }

    private static void disconnect(InfrastructureSavedData wires, BlockPos source, BlockPos primary) {
        for (int n = 0; n < 2; n++)
            wires.removeConnectionNoDrops(new InWorldNodeConnection(new InWorldNode(n, source), new InWorldNode(n, primary)));
    }

    private static final class Collector {
        final GameTestHelper helper;
        final List<TrainTractionGameTests.Rig> rigs;
        final BlockPos collector;
        final BlockPos distantFeed;
        final String key = UUID.randomUUID().toString();

        Collector(GameTestHelper helper, List<TrainTractionGameTests.Rig> rigs, BlockPos collector, BlockPos distantFeed) {
            this.helper = helper;
            this.rigs = rigs;
            this.collector = collector;
            this.distantFeed = distantFeed;
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void connect(AddToElectricGraphEvent event) {
            if (event.level != helper.getLevel()) return;
            // Equivalent resistance of a long contact wire, without folding hundreds of metres into the test box.
            event.builder.connect(new InWorldNode(0, distantFeed), new InWorldNode(0, collector), ElectricalProperties.resistor(4));
            for (int i = 0; i < rigs.size(); i++) {
                var train = rigs.get(i).train();
                var data = ((ICEETrainExtension)train).getElectricTrainData();
                data.connectedWireState = event.sd.wireSimulationState;
                data.trainNode = new AttachedNode(i, "crt_substation_collect_" + key);
                data.groundNode = new AttachedNode(i, "crt_substation_return_" + key);
                event.builder.addNode(data.trainNode);
                event.builder.addNode(data.groundNode);
                event.builder.ground(data.groundNode, 10);
                event.builder.connect(new InWorldNode(0, collector), data.trainNode, ElectricalProperties.resistor(.05));
                var state = TrainTraction.state(train);
                state.demandUntil = TrainTraction.currentTick() + 3;
                state.requestedDrive = state.ratedElectric / state.efficiency;
                TrainTraction.configureLoad(train, event);
            }
        }

        void close() {
            NeoForge.EVENT_BUS.unregister(this);
            rigs.forEach(rig -> Create.RAILWAYS.trains.remove(rig.train().id));
        }

    }
}
