package net.createtraincontrol.train;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Server overworld SavedData survives train entity unloading and server restarts. */
public final class TrainAssemblyData extends SavedData {
    private static final String ID = "create_frontier_science_train_assemblies";
    private final Map<UUID, TrainAssembly> trains = new HashMap<>();
    private final Map<UUID, Double> dieselCredits = new HashMap<>();
    private final Map<UUID, Double> reservoirs = new HashMap<>();
    /** The speed limit each end of a train is under, blocks per tick; trains under none are left out. */
    private final Map<UUID, double[]> limits = new HashMap<>();

    public double[] limits(UUID train) {
        return limits.getOrDefault(train, new double[] {TrainProtection.NONE, TrainProtection.NONE});
    }

    public void limits(UUID train, double[] ends) {
        if (ends[0] == TrainProtection.NONE && ends[1] == TrainProtection.NONE) {
            limits.remove(train);
        } else {
            limits.put(train, ends);
        }
        setDirty();
    }

    /** Main reservoir pressure in kPa; a train without a record is full. */
    public double mainReservoir(UUID train) {
        return reservoirs.getOrDefault(train, TrainAir.FULL);
    }

    public void mainReservoir(UUID train, double kpa) {
        kpa = Double.isFinite(kpa) ? Math.clamp(kpa, 0, TrainAir.FULL) : TrainAir.FULL;
        if (kpa != mainReservoir(train)) {
            if (kpa == TrainAir.FULL) {
                reservoirs.remove(train);
            } else {
                reservoirs.put(train, kpa);
            }
            setDirty();
        }
    }

    public double dieselCredit(UUID train) {
        return dieselCredits.getOrDefault(train, 0d);
    }

    public void dieselCredit(UUID train, double credit) {
        credit = Double.isFinite(credit) ? Math.clamp(credit, 0, 1) : 0;
        if (credit != dieselCredit(train)) {
            if (credit == 0) {
                dieselCredits.remove(train);
            } else {
                dieselCredits.put(train, credit);
            }
            setDirty();
        }
    }

    public static TrainAssemblyData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(new Factory<>(TrainAssemblyData::new, TrainAssemblyData::load), ID);
    }

    public TrainAssembly getOrCapture(ServerLevel level, Train train) {
        var existing = trains.get(train.id);
        if (existing != null) {
            return existing;
        }
        var measured = TrainAssembly.capture(level, train);
        trains.put(train.id, measured);
        setDirty();
        return measured;
    }

    public void replace(UUID train, TrainAssembly assembly) {
        trains.put(train, assembly);
        setDirty();
    }

    public void retain(Set<UUID> live) {
        if (trains.keySet().retainAll(live)) {
            setDirty();
        }
        if (dieselCredits.keySet().retainAll(live)) {
            setDirty();
        }
        if (reservoirs.keySet().retainAll(live)) {
            setDirty();
        }
        if (limits.keySet().retainAll(live)) {
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Version", 3);
        var entries = new ListTag();
        trains.forEach((id, data) -> {
            var entry = data.save();
            entry.putUUID("Id", id);
            entry.putDouble("DieselCredit", dieselCredit(id));
            if (reservoirs.containsKey(id)) {
                entry.putDouble("MainReservoir", reservoirs.get(id));
            }
            if (limits.containsKey(id)) {
                // Stored in km/h; a missing or zero value is no limit.
                entry.putDouble("HeadLimit", stored(limits.get(id)[0]));
                entry.putDouble("TailLimit", stored(limits.get(id)[1]));
            }
            entries.add(entry);
        });
        tag.put("Trains", entries);
        return tag;
    }

    private static double stored(double limit) {
        return limit == TrainProtection.NONE ? 0 : limit * 72;
    }

    private static double loaded(double kilometresPerHour) {
        return Double.isFinite(kilometresPerHour) && kilometresPerHour > 0 ? kilometresPerHour / 72 : TrainProtection.NONE;
    }

    public static TrainAssemblyData load(CompoundTag tag, HolderLookup.Provider registries) {
        var result = new TrainAssemblyData();
        var entries = tag.getList("Trains", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.getCompound(i);
            try {
                result.trains.put(entry.getUUID("Id"), TrainAssembly.load(entry));
                double credit = entry.getDouble("DieselCredit");
                if (Double.isFinite(credit) && credit > 0 && credit <= 1) {
                    result.dieselCredits.put(entry.getUUID("Id"), credit);
                }
                if (entry.contains("MainReservoir")) {
                    double kpa = entry.getDouble("MainReservoir");
                    if (Double.isFinite(kpa) && kpa >= 0 && kpa < TrainAir.FULL) {
                        result.reservoirs.put(entry.getUUID("Id"), kpa);
                    }
                }
                double head = entry.getDouble("HeadLimit");
                double tail = entry.getDouble("TailLimit");
                if (head > 0 || tail > 0) {
                    result.limits.put(entry.getUUID("Id"), new double[] {loaded(head), loaded(tail)});
                }
            } catch (RuntimeException failure) {
                org.slf4j.LoggerFactory.getLogger(TrainAssemblyData.class).warn("Discarding invalid train assembly data; it will be captured once on load", failure);
            }
        }
        if (tag.getInt("Version") < 3) {
            result.setDirty();
        }
        return result;
    }
}
