package net.createtraincontrol.train;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.signal.SingleBlockEntityEdgePoint;
import net.createtraincontrol.block.entity.SpeedLimitSignBlockEntity;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;

/** A point on the track where a speed limit starts or is lifted, for trains passing the way its sign faces. */
public class SpeedLimitPoint extends SingleBlockEntityEdgePoint {
    /** km/h; 0 lifts the limit. */
    private volatile int limit;

    public void limit(int kilometresPerHour) {
        limit = Math.max(0, kilometresPerHour);
    }

    public int limit() {
        return limit;
    }

    /** Blocks per tick; infinite where the sign lifts the limit. */
    public double speed() {
        return limit <= 0 ? Double.POSITIVE_INFINITY : limit / 72d;
    }

    /** Whether the sign speaks to a train heading for this node. Create lays the edge out in the direction the sign was aimed. */
    public boolean governs(TrackNode ahead) {
        return isPrimary(ahead);
    }

    @Override
    public void blockEntityAdded(BlockEntity blockEntity, boolean front) {
        super.blockEntityAdded(blockEntity, front);
        if (blockEntity instanceof SpeedLimitSignBlockEntity sign) {
            limit(sign.limit());
        }
    }

    @Override
    public void read(CompoundTag nbt, HolderLookup.Provider registries, boolean migration, DimensionPalette dimensions) {
        super.read(nbt, registries, migration, dimensions);
        limit(nbt.getInt("Limit"));
    }

    @Override
    public void write(CompoundTag nbt, HolderLookup.Provider registries, DimensionPalette dimensions) {
        super.write(nbt, registries, dimensions);
        nbt.putInt("Limit", limit);
    }

    /**
     * Puts every sign of the graph back on the edges it stands on. A track edge lists its points by their type's id, and
     * edges saved under the CFS id lost their signs when loaded; trains and ATS see only what the edges list.
     */
    public static void attachAll(TrackGraph graph) {
        for (var point : graph.getPoints(net.createtraincontrol.registry.CTTrains.SPEED_LIMIT)) {
            var nodes = point.edgeLocation.map(graph::locateNode);
            if (nodes.getFirst() == null || nodes.getSecond() == null) {
                continue;
            }
            for (boolean forward : new boolean[] {true, false}) {
                var edge = graph.getConnectionsFrom(nodes.get(forward)).get(nodes.get(!forward));
                if (edge != null && !edge.getEdgeData().getPoints().contains(point)) {
                    edge.getEdgeData().addPoint(graph, point);
                }
            }
        }
    }
}
