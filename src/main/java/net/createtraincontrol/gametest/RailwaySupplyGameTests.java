package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;

import java.util.List;
import java.util.Map;
import java.util.Set;
import com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNodeConnection;
import com.george_vi.electroenergetics.foundation.scroll_value.VoltageScrollValueBehaviour;
import com.george_vi.electroenergetics.simulation.CircuitBuilder;
import com.george_vi.electroenergetics.simulation.SimulationResults;
import com.george_vi.electroenergetics.simulation.infrastructure.CatenaryConnectionData;
import com.george_vi.electroenergetics.simulation.infrastructure.ConnectionEntry;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.george_vi.electroenergetics.simulation.infrastructure.WireLifetimeModule;
import com.george_vi.electroenergetics.simulation.infrastructure.WireSimulationState;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import net.createfrontier.CreateFrontier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Dependency integration checks behind the railway supply investigation. */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class RailwaySupplyGameTests {
    @GameTest(template = "test_empty", timeoutTicks = 60)
    public static void creativeSourceDeviceWritesDoNotUpdateItsPersistedVoltageSetting(GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(1, 1, 1));
        h.getLevel().setBlockAndUpdate(pos, BuiltInRegistries.BLOCK.get(
            ResourceLocation.fromNamespaceAndPath("electroenergetics", "creative_battery")).defaultBlockState());
        h.runAfterDelay(10, () -> {
            var source = DevicesSavedData.load(h.getLevel()).getDevice(pos, CreativeBatteryDevice.class);
            var be = (SmartBlockEntity)h.getLevel().getBlockEntity(pos);
            var voltage = (VoltageScrollValueBehaviour)be.getBehaviour(ScrollValueBehaviour.TYPE);
            h.assertTrue(source != null && voltage.getVoltage() == 300, "Native source setting starts at 300 V");
            source.voltage = 3000;
            h.runAfterDelay(10, () -> {
                h.assertTrue(source.voltage == 3000 && voltage.getVoltage() == 300,
                    "Direct simulation field writes leave the native setting at 300 V through normal ticks");
                h.assertTrue(be.saveWithFullMetadata(h.getLevel().registryAccess()).getInt("ScrollValue") == 300000,
                    "The mismatched native setting would be saved to the chunk");
                voltage.setValue(3000000);
                h.assertTrue(source.voltage == 3000 && voltage.getVoltage() == 3000,
                    "The native value-setting callback can keep device and UI at 3000 V");
                h.assertTrue(be.saveWithFullMetadata(h.getLevel().registryAccess()).getInt("ScrollValue") == 3000000,
                    "The correctly scaled setting persists as 3000000");
                h.succeed();
            });
        });
    }

    @GameTest(template = "test_empty")
    public static void nativeCopperCatenaryCoolsAtGtoCurrentAndHeatsAtIgbtAndSicCurrent(GameTestHelper h) {
        // An isolated connection collection prevents this controlled current sample from
        // interfering with CEE's asynchronous live world network. Invoke CEE's real module.
        double[] amps = {377000d / 3000, (600000d / .92 + 2000) / 3000, (1000000d / .98 + 2000) / 3000};
        for (int i = 0; i < amps.length; i++) {
            var first = new InWorldNode(0, h.absolutePos(new BlockPos(1, 1, 1)));
            var second = new InWorldNode(0, h.absolutePos(new BlockPos(2, 1, 1)));
            var key = new InWorldNodeConnection(first, second);
            var wire = new CatenaryConnectionData(4900, false, 10);
            var entry = new ConnectionEntry(first.sourcePos().getCenter(), second.sourcePos().getCenter(),
                List.of(), wire, new AABB(first.sourcePos().getCenter(), second.sourcePos().getCenter()), true, List.of());
            var sd = InfrastructureSavedData.load(h.getLevel());
            var isolated = new WireSimulationState(sd, h.getLevel()) {
                @Override
                public Set<Map.Entry<InWorldNodeConnection, ConnectionEntry>> getAllConnections() {
                    return Map.of(key, entry).entrySet();
                }
            };
            var circuit = new CircuitBuilder(Set.of(first, second));
            double[] voltages = new double[2];
            // InWorldNodeConnection canonicalizes endpoint order. Use its reference
            // direction: CEE 1.1.4's uncut-wire heat path currently keeps the sign.
            voltages[circuit.getNode(key.node1()).ordinal] = amps[i] * entry.resistance * wire.length;
            var results = new SimulationResults(voltages, 1, new Object2DoubleOpenHashMap<>(), circuit, sd);
            new WireLifetimeModule(sd, h.getLevel(), isolated).finishSimulation(results);
            h.assertTrue(i == 0 ? wire.temperature < 4900 : wire.temperature > 4900,
                "CEE native thermal response at " + amps[i] + " A: " + wire.temperature);
            float forward = wire.temperature;
            wire.temperature = 4900;
            voltages[circuit.getNode(key.node1()).ordinal] *= -1;
            new WireLifetimeModule(sd, h.getLevel(), isolated).finishSimulation(results);
            org.slf4j.LoggerFactory.getLogger(RailwaySupplyGameTests.class).info(
                "RAIL SUPPLY native uncut wire: {} A, forward heat {}, reverse heat {} (initial 4900)",
                amps[i], forward, wire.temperature);
        }
        h.succeed();
    }
}
