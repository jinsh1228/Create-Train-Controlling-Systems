package net.createtraincontrol.train;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.simibubi.create.Create;
import com.simibubi.create.api.contraption.storage.item.WrapperMountedItemStorage;
import com.simibubi.create.content.trains.entity.Train;
import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createtraincontrol.registry.CTTrains;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;

/** Zero-slot mounted data: Create owns persistence and unmounting, CEE owns the live timed charge. */
public class TrainBatteryStorage extends WrapperMountedItemStorage<ItemStackHandler> {
    public static final MapCodec<TrainBatteryStorage> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
        Codec.doubleRange(0, 1).fieldOf("charge").forGetter(storage -> storage.charge),
        Codec.STRING.optionalFieldOf("bound_train", "").forGetter(storage -> storage.boundTrain)
    ).apply(i, TrainBatteryStorage::new));
    private double charge;
    private String boundTrain;

    public TrainBatteryStorage(double charge, String boundTrain) {
        super(CTTrains.BATTERY_STORAGE.get(), new ItemStackHandler(0));
        this.charge = Double.isFinite(charge) ? Math.clamp(charge, 0, 1) : 0;
        this.boundTrain = boundTrain;
    }

    public double charge() {
        return charge;
    }

    public static List<TrainBatteryStorage> bind(Train train) {
        var batteries = new ArrayList<TrainBatteryStorage>();
        for (var carriage : train.carriages) {
            if (carriage.storage == null) {
                return null;
            }
            for (var storage : carriage.storage.getAllItemStorages().values()) {
                if (storage instanceof TrainBatteryStorage battery) {
                    batteries.add(battery);
                }
            }
        }
        var data = ((ICEETrainExtension)train).getElectricTrainData();
        for (var battery : batteries) {
            if (!battery.boundTrain.equals(train.id.toString())) {
                data.accumulatorCharge = Math.clamp(data.accumulatorCharge + battery.charge, 0, data.accumulators);
                battery.boundTrain = train.id.toString();
            }
        }
        return List.copyOf(batteries);
    }

    public static double fraction(Train train) {
        var data = ((ICEETrainExtension)train).getElectricTrainData();
        return data.accumulators <= 0 || !Double.isFinite(data.accumulatorCharge) ? 0
            : Math.clamp(data.accumulatorCharge / data.accumulators, 0, 1);
    }

    public static void sync(Train train) {
        var state = TrainTraction.state(train);
        if (state != null && state.batteries != null) {
            double fraction = fraction(train);
            state.batteries.forEach(battery -> battery.charge = fraction);
        }
    }

    @Override
    public boolean handleInteraction(ServerPlayer player, com.simibubi.create.content.contraptions.Contraption contraption,
        net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo info) {
        return false;
    }

    @Override
    public void unmount(Level level, BlockState state, BlockPos pos, BlockEntity be) {
        if (be instanceof UnderfloorBlockEntity battery) {
            Train train = null;
            try {
                train = Create.RAILWAYS.trains.get(UUID.fromString(boundTrain));
            } catch (IllegalArgumentException ignored) {
                // A freshly mounted or legacy save has no owner until the first server traction update.
            }
            battery.restoreBattery(train == null ? charge : fraction(train));
        }
    }
}
