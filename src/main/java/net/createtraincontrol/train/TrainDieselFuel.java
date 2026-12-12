package net.createtraincontrol.train;

import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

/** Uses Create's mounted storage API, including addon handlers and unloaded carriages. */
public final class TrainDieselFuel {
    private TrainDieselFuel() { }

    public static double available(ServerLevel level, Train train) {
        double fuel = TrainAssemblyData.get(level).dieselCredit(train.id);
        for (var carriage : train.carriages) {
            if (carriage.storage == null) {
                continue;
            }
            for (var storage : carriage.storage.getFluids().storages.values()) {
                if (storage instanceof UnderfloorTankStorage tank) {
                    fuel += tank.available();
                } else {
                    for (int i = 0; i < storage.getTanks(); i++) {
                        var fluid = storage.getFluidInTank(i);
                        if (UnderfloorTankStorage.isDiesel(fluid)) {
                            fuel += storage.drain(fluid.copy(), FluidAction.SIMULATE).getAmount();
                        }
                    }
                }
            }
        }
        return fuel;
    }

    public static double consume(ServerLevel level, Train train, double requested) {
        if (!Double.isFinite(requested) || requested <= 0) {
            return 0;
        }
        var saved = TrainAssemblyData.get(level);
        double credit = saved.dieselCredit(train.id);
        double used = Math.min(credit, requested);
        credit -= used;
        for (var carriage : train.carriages) {
            if (carriage.storage == null) {
                continue;
            }
            for (var storage : carriage.storage.getFluids().storages.values()) {
                double remaining = requested - used;
                if (remaining <= 0) {
                    break;
                }
                if (storage instanceof UnderfloorTankStorage tank) {
                    used += tank.consume(remaining);
                    continue;
                }
                for (int i = 0; i < storage.getTanks() && used < requested; i++) {
                    var fluid = storage.getFluidInTank(i);
                    if (!UnderfloorTankStorage.isDiesel(fluid)) {
                        continue;
                    }
                    int amount = (int)Math.min(Integer.MAX_VALUE, Math.ceil(requested - used));
                    var drained = storage.drain(fluid.copyWithAmount(amount), FluidAction.EXECUTE);
                    if (!UnderfloorTankStorage.isDiesel(drained)) {
                        continue;
                    }
                    double work = Math.min(requested - used, drained.getAmount());
                    used += work;
                    credit += drained.getAmount() - work;
                }
            }
        }
        saved.dieselCredit(train.id, credit);
        return used;
    }
}
