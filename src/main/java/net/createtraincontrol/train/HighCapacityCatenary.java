package net.createtraincontrol.train;

import net.createtraincontrol.registry.CTWires;

import java.util.Map;
import com.george_vi.electroenergetics.content.railway_electrification.catenary.CatenaryConnection;
import com.george_vi.electroenergetics.simulation.WireType;
import com.george_vi.electroenergetics.simulation.infrastructure.CatenaryConnectionData;
import com.george_vi.electroenergetics.simulation.infrastructure.InfrastructureSavedData;
import net.createfrontier.registry.FSWires;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Keeps CEE's native pantograph, catenary geometry, synchronization and save topology. */
public final class HighCapacityCatenary {
    private static final ThreadLocal<Boolean> PLACING = ThreadLocal.withInitial(() -> false);
    private static final String MARKER = "CFSHighCapacity";

    public interface Access {
        Map<CatenaryConnection, CatenaryConnectionData> frontier$catenaryData();
    }

    public static final class Data extends CatenaryConnectionData {
        public Data(float temperature, boolean low, double length) {
            super(temperature, low, length);
        }

        @Override
        public WireType wireType() {
            return CTWires.HIGH_CAPACITY.get();
        }

        @Override
        public double getResistance() {
            return Math.max(1e-5, wireType().getResistance() * length);
        }
    }

    private HighCapacityCatenary() { }

    public static CatenaryConnectionData created(CatenaryConnectionData original) {
        return PLACING.get() ? new Data(original.temperature, original.isLow, original.length) : original;
    }

    public static void connect(InfrastructureSavedData sd, BlockPos first, BlockPos second) {
        boolean previous = PLACING.get();
        PLACING.set(true);
        try {
            sd.connectCatenary(first, second);
            sd.setDirty();
        } finally {
            if (previous) {
                PLACING.set(true);
            } else {
                PLACING.remove();
            }
        }
    }

    public static void saved(InfrastructureSavedData sd, CompoundTag tag) {
        var data = ((Access)sd).frontier$catenaryData();
        for (var entry : tag.getList("Catenary", Tag.TAG_COMPOUND)) {
            var fromTag = (CompoundTag)entry;
            BlockPos from = pos(fromTag.getIntArray("From"));
            if (from == null) {
                continue;
            }
            for (var raw : fromTag.getList("Connections", Tag.TAG_COMPOUND)) {
                var connection = (CompoundTag)raw;
                BlockPos to = pos(connection.getIntArray("Pos"));
                if (to != null && data.get(new CatenaryConnection(from, to)) instanceof Data) {
                    connection.putBoolean(MARKER, true);
                }
            }
        }
    }

    public static void loaded(InfrastructureSavedData sd, CompoundTag tag) {
        var data = ((Access)sd).frontier$catenaryData();
        for (var entry : tag.getList("Catenary", Tag.TAG_COMPOUND)) {
            var fromTag = (CompoundTag)entry;
            BlockPos from = pos(fromTag.getIntArray("From"));
            if (from == null) {
                continue;
            }
            for (var raw : fromTag.getList("Connections", Tag.TAG_COMPOUND)) {
                var connection = (CompoundTag)raw;
                BlockPos to = pos(connection.getIntArray("Pos"));
                if (to != null && connection.getBoolean(MARKER)) {
                    var key = new CatenaryConnection(from, to);
                    var original = data.get(key);
                    if (original != null && !(original instanceof Data)) {
                        data.put(key, new Data(original.temperature, original.isLow, original.length));
                    }
                }
            }
        }
    }

    private static BlockPos pos(int[] coordinates) {
        return coordinates.length == 3 ? new BlockPos(coordinates[0], coordinates[1], coordinates[2]) : null;
    }
}
