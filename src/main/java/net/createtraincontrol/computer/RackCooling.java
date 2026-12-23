package net.createtraincontrol.computer;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

/**
 * Water cooling of a server rack. Every watt the rack draws from CEE becomes heat in the rack; nothing else takes it
 * away, so a rack without cooling water only heats up. Water from the inlet passes through the rack once a second and leaves at the
 * rack's temperature as warm water, carrying {@link #JOULES_PER_MB_KELVIN} per millibucket and kelvin.
 * All values are provisional.
 */
public final class RackCooling {
    /** Heat that warms the rack by one kelvin, in joules. */
    public static final double HEAT_CAPACITY = 1500;
    public static final double JOULES_PER_MB_KELVIN = 4.18;
    /** Water that passes through the rack each second, in millibuckets. */
    public static final int FLOW = 5, TANK = 1000, EXCHANGE_TICKS = 20;
    /** The rack slows by 10 % for every 5 °C from {@link #SLOW_CELSIUS}, stops at {@link #STOP_CELSIUS} and starts again below {@link #RESUME_CELSIUS}. */
    public static final double SLOW_CELSIUS = 70, SLOW_STEP = 5, STOP_CELSIUS = 90, RESUME_CELSIUS = 60;
    /** Cooling water and a cold rack are at 20 °C. */
    private static final double WATER_KELVIN = 293.15, ZERO_CELSIUS = 273.15, MAX_KELVIN = 1000;

    public final FluidTank water = new FluidTank(TANK, stack -> stack.is(Fluids.WATER));
    public final FluidTank warm = new FluidTank(TANK, stack -> stack.is(Fluids.WATER));
    private double kelvin = WATER_KELVIN;
    private boolean locked;
    private int timer;

    /** The inlet: takes cooling water, gives nothing back. */
    public final IFluidHandler inlet = new Port(true);
    /** The outlet: gives the warm water, takes nothing. */
    public final IFluidHandler outlet = new Port(false);

    /** Adds one tick of the rack's draw as heat, and once a second lets water through. True when something worth showing changed. */
    public boolean tick(double watts) {
        if (watts > 0 && Double.isFinite(watts)) {
            kelvin = Math.min(MAX_KELVIN, kelvin + watts / 20 / HEAT_CAPACITY);
        }
        if (++timer < EXCHANGE_TICKS) {
            return false;
        }
        timer = 0;
        exchange();
        if (locked && celsius() <= RESUME_CELSIUS) {
            locked = false;
        }
        return true;
    }

    /** Lets up to {@link #FLOW} of water through, when there is warm-water room for it. */
    void exchange() {
        int amount = Math.min(FLOW, Math.min(water.getFluidAmount(), warm.getCapacity() - warm.getFluidAmount()));
        if (amount <= 0) {
            return;
        }
        double inlet = WATER_KELVIN;
        // The water leaves at the rack's temperature: the heat it takes is its warming, which also warms a colder rack.
        double joules = amount * JOULES_PER_MB_KELVIN * (kelvin - inlet);
        var out = water.drain(amount, IFluidHandler.FluidAction.EXECUTE);
        kelvin -= joules / HEAT_CAPACITY;
        warm.fill(out, IFluidHandler.FluidAction.EXECUTE);
    }

    public double kelvin() {
        return kelvin;
    }

    public double celsius() {
        return kelvin - ZERO_CELSIUS;
    }

    /** The share of its speed the rack keeps at this temperature: 1 below 70 °C, then 10 % less for every 5 °C. */
    public double factor() {
        return factor(celsius());
    }

    public static double factor(double celsius) {
        if (celsius < SLOW_CELSIUS) {
            return 1;
        }
        int steps = (int) Math.floor((celsius - SLOW_CELSIUS) / SLOW_STEP) + 1;
        return Math.max(.1, 1 - .1 * steps);
    }

    public boolean overheated() {
        return celsius() >= STOP_CELSIUS;
    }

    /** After an overheat stop the rack does not start until it has cooled below {@link #RESUME_CELSIUS}. */
    public boolean locked() {
        return locked;
    }

    void lock() {
        locked = true;
    }

    /** For GameTests and Ponder scenes. */
    public void setCelsius(double celsius) {
        kelvin = celsius + ZERO_CELSIUS;
        if (celsius <= RESUME_CELSIUS) {
            locked = false;
        }
    }

    public void write(CompoundTag tag, HolderLookup.Provider lookup) {
        tag.put("CoolingWater", water.writeToNBT(lookup, new CompoundTag()));
        tag.put("CoolingWarm", warm.writeToNBT(lookup, new CompoundTag()));
        tag.putDouble("RackKelvin", kelvin);
        tag.putBoolean("RackHot", locked);
    }

    public void read(CompoundTag tag, HolderLookup.Provider lookup) {
        water.readFromNBT(lookup, tag.getCompound("CoolingWater"));
        warm.readFromNBT(lookup, tag.getCompound("CoolingWarm"));
        double saved = tag.contains("RackKelvin") ? tag.getDouble("RackKelvin") : WATER_KELVIN;
        kelvin = Double.isFinite(saved) ? Math.clamp(saved, 1, MAX_KELVIN) : WATER_KELVIN;
        locked = tag.getBoolean("RackHot");
    }

    private final class Port implements IFluidHandler {
        private final boolean in;

        Port(boolean in) {
            this.in = in;
        }

        private FluidTank tank() {
            return in ? water : warm;
        }

        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return tank().getFluid();
        }

        @Override
        public int getTankCapacity(int tank) {
            return TANK;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return in && water.isFluidValid(stack);
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            return in ? water.fill(resource, action) : 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return in ? FluidStack.EMPTY : warm.drain(resource, action);
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            return in ? FluidStack.EMPTY : warm.drain(maxDrain, action);
        }
    }
}
