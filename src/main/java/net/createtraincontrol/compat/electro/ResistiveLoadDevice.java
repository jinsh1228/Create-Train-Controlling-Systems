package net.createtraincontrol.compat.electro;

import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.george_vi.electroenergetics.devices.device.SimulatedDeviceType;
import com.george_vi.electroenergetics.foundation.device.SimpleElectricalDevice;
import com.george_vi.electroenergetics.simulation.BridgeCollector;
import com.george_vi.electroenergetics.simulation.SimulationResults;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

public class ResistiveLoadDevice extends SimpleElectricalDevice {
    private boolean connected;
    private double solvedResistance;

    public ResistiveLoadDevice(Level level, BlockPos pos, DevicesSavedData data, SimulatedDeviceType<?> type) {
        super(level, pos, data, type);
    }

    private ResistiveLoad load() {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof ResistiveLoad load ? load : null;
    }

    @Override
    public void preTick(BridgeCollector collector) {
        var load = load();
        double ohms = load == null ? 0 : load.ohms();
        solvedResistance = ohms;
        connected = ohms > 0;
        if (connected)
            collector.builder(pos).resistor(0, 1, ohms);
    }

    @Override
    public void postTick(SimulationResults results) {
        var load = load();
        if (load != null)
            load.acceptSolution(solvedResistance, connected ? results.getVoltageAtSqr(pos, 0, 1) : 0);
    }
}
