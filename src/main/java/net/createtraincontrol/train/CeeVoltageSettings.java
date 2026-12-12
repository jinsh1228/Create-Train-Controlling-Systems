package net.createtraincontrol.train;

import com.george_vi.electroenergetics.content.creative_battery.CreativeBatteryDevice;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.george_vi.electroenergetics.foundation.scroll_value.VoltageScrollValueBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Development-world source controls must persist the same setting as CEE's native UI. */
public final class CeeVoltageSettings {
    private CeeVoltageSettings() { }

    public static void set(ServerLevel level, BlockPos pos, double volts) {
        if (!Double.isFinite(volts) || volts < 0 || volts > 1_000_000) {
            throw new IllegalArgumentException("Invalid source voltage");
        }
        var device = DevicesSavedData.load(level).getDevice(pos, CreativeBatteryDevice.class);
        if (device == null || !(level.getBlockEntity(pos) instanceof SmartBlockEntity be)
            || !(be.getBehaviour(ScrollValueBehaviour.TYPE) instanceof VoltageScrollValueBehaviour setting)) {
            throw new IllegalStateException("CEE source has no voltage setting at " + pos);
        }
        int value = (int)Math.round(volts * 1000);
        setting.setValue(value);
        // A matching UI value does not call its callback again after a legacy mismatch.
        device.voltage = value / 1000d;
        device.acFrequency = 0;
        be.notifyUpdate();
        DevicesSavedData.load(level).setDirty();
    }
}
