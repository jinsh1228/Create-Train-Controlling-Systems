package net.createtraincontrol.registry;

import com.george_vi.electroenergetics.CEERegistries;
import com.george_vi.electroenergetics.devices.device.SimulatedDeviceType;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.compat.electro.ResistiveLoadDevice;
import net.createtraincontrol.train.MonorailPower;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Devices of this mod in the Electro Energetics circuit. */
public final class CTDevices {
    private static final DeferredRegister<SimulatedDeviceType<?>> DEVICES = DeferredRegister.create(CEERegistries.SIMULATED_DEVICE_TYPE, CreateTrainControl.MOD_ID);
    public static final DeferredHolder<SimulatedDeviceType<?>, SimulatedDeviceType<MonorailPower.Feeder>> MONORAIL_FEED = DEVICES.register("monorail_feed",
        () -> new SimulatedDeviceType<>(CreateTrainControl.location("monorail_feed"), (type, level, pos, data) -> new MonorailPower.Feeder(level, pos, data, type)));

    /** Computers and boards: a plain resistance across their two terminals. */
    public static final DeferredHolder<SimulatedDeviceType<?>, SimulatedDeviceType<ResistiveLoadDevice>> RESISTIVE_LOAD = DEVICES.register("resistive_load",
        () -> new SimulatedDeviceType<>(CreateTrainControl.location("resistive_load"), (type, level, pos, data) -> new ResistiveLoadDevice(level, pos, data, type)));

    static {
        LegacyIds.moved(DEVICES, "monorail_feed");
        LegacyIds.ported(DEVICES, "resistive_load", "resistive_load");
    }

    private CTDevices() { }

    public static void register(IEventBus bus) {
        DEVICES.register(bus);
    }
}
