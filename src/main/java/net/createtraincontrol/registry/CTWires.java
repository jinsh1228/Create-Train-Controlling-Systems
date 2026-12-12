package net.createtraincontrol.registry;

import com.george_vi.electroenergetics.CEEPartialModels;
import com.george_vi.electroenergetics.CEERegistries;
import com.george_vi.electroenergetics.config.CEEConfigs;
import com.george_vi.electroenergetics.simulation.WireType;
import net.createtraincontrol.CreateTrainControl;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The railway feeder wire: overhead catenary, substation and monorail feed runs. */
public final class CTWires {
    public static final double AMPERES = 2000;
    public static final double VOLTS = 30000;
    private static final DeferredRegister<WireType> TYPES = DeferredRegister.create(CEERegistries.WIRE_TYPE, CreateTrainControl.MOD_ID);
    public static final DeferredHolder<WireType, WireType> HIGH_CAPACITY = TYPES.register("high_capacity",
        () -> new WireType.Builder(CEEPartialModels.COPPER_WIRE_SEGMENT)
            .resistance(() -> CEEConfigs.server().resistanceValues.wireResistance.get() * .5)
            .maxTemperature(() -> 5000d)
            .maxLength(() -> CEEConfigs.server().maxWireLength.get())
            .thickness(.1875f)
            .droppedItem(CTItems.HIGH_CAPACITY_WIRE)
            .spoolItem(() -> CTItems.HIGH_CAPACITY_SPOOL.get())
            .build());

    static {
        LegacyIds.moved(TYPES, "high_capacity");
    }

    private CTWires() { }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
    }
}
