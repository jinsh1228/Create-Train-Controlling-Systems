package net.createtraincontrol.train;

import net.createtraincontrol.registry.CTWires;

import java.util.AbstractSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import com.google.common.collect.Iterators;
import com.george_vi.electroenergetics.config.CEEConfigs;
import com.george_vi.electroenergetics.foundation.device.ElectricalDevice;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNodeConnection;
import com.george_vi.electroenergetics.foundation.nodes.Node;
import com.george_vi.electroenergetics.simulation.SimulationResults;
import com.george_vi.electroenergetics.simulation.infrastructure.ConnectionEntry;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import com.george_vi.electroenergetics.simulation.infrastructure.WireLifetimeModule;
import com.george_vi.electroenergetics.simulation.infrastructure.WireSimulationState;
import net.createfrontier.registry.FSWires;
import net.minecraft.server.level.ServerLevel;

/** Native thermal behavior for other mods' wires; rated-current heat for CFS wires only. */
public final class TractionWireLifetime extends WireLifetimeModule {
    private final InfrastructureSavedData infrastructure;
    private final ServerLevel world;
    private final WireSimulationState wires;

    public TractionWireLifetime(InfrastructureSavedData sd, ServerLevel level, WireSimulationState state) {
        super(sd, level, new WireSimulationState(sd, level) {
            private final Set<Map.Entry<InWorldNodeConnection, ConnectionEntry>> ordinary = new AbstractSet<>() {
                @Override
                public Iterator<Map.Entry<InWorldNodeConnection, ConnectionEntry>> iterator() {
                    return Iterators.filter(state.getAllConnections().iterator(), e -> !highCapacity(e.getValue()));
                }

                @Override
                public int size() {
                    return (int)state.getAllConnections().stream().filter(e -> !highCapacity(e.getValue())).count();
                }
            };

            @Override
            public Set<Map.Entry<InWorldNodeConnection, ConnectionEntry>> getAllConnections() {
                return ordinary;
            }
        });
        infrastructure = sd;
        world = level;
        wires = state;
    }

    private static boolean highCapacity(ConnectionEntry entry) {
        return entry.wireData.wireType() == CTWires.HIGH_CAPACITY.get();
    }

    public static double current(SimulationResults results, InWorldNodeConnection connection, ConnectionEntry data) {
        double totalResistance = Math.max(1e-12, data.resistance * data.wireData.length);
        double max = 0, fraction = 0;
        Node previous = connection.node1();
        if (data.cuts != null) {
            for (var cut : data.cuts) {
                double next = Math.clamp(cut.point(), 0, 1);
                if (next > fraction + 1e-6) {
                    max = Math.max(max, Math.abs(results.getVoltageAt(previous, cut.node())) / (totalResistance * (next - fraction)));
                }
                previous = cut.node();
                fraction = next;
            }
        }
        if (fraction < 1 - 1e-6) {
            max = Math.max(max, Math.abs(results.getVoltageAt(previous, connection.node2())) / (totalResistance * (1 - fraction)));
        }
        return max;
    }

    public static float temperature(float previous, double current, double voltage) {
        double heat = Math.min(1000, Math.abs(current) * 199.8 / CTWires.AMPERES);
        double next = Math.max(0, previous - 33.3 + heat / (1 + Math.max(0, previous) / 1000));
        if (Math.abs(voltage) > CTWires.VOLTS) {
            next = Math.max(previous + 100, next);
        }
        return (float)next;
    }

    @Override
    public void finishSimulation(SimulationResults results) {
        super.finishSimulation(results);
        if (!CEEConfigs.server().wiresBreak.get()) {
            return;
        }
        boolean changed = false;
        InWorldNodeConnection broken = null;
        ConnectionEntry brokenData = null;
        for (var entry : wires.getAllConnections()) {
            var data = entry.getValue();
            if (!highCapacity(data)) {
                continue;
            }
            var connection = entry.getKey();
            float previous = data.wireData.temperature;
            double voltage = data.getWireVoltageToGround(results, connection.node1(), connection.node2());
            float next = temperature(previous, current(results, connection, data), voltage);
            data.wireData.temperature = next;
            changed |= next != previous;
            if (next > 4250 && world.getGameTime() % 20 == 0 && world.isLoaded(connection.node1().sourcePos())) {
                ElectricalDevice.showOverheatingParticles(world, connection.node1().sourcePos());
            }
            if (next > 5000 && next > previous && (brokenData == null || data.wireData.length > brokenData.wireData.length)) {
                broken = connection;
                brokenData = data;
            }
        }
        if (changed) {
            infrastructure.setDirty();
        }
        if (broken != null && world.random.nextFloat() > .96f) {
            if (brokenData.isCatenary) {
                infrastructure.removeCatenary(broken.node1().sourcePos(), broken.node2().sourcePos());
            } else {
                infrastructure.removeConnection(broken);
            }
        }
    }
}
