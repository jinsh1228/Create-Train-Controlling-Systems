package net.createtraincontrol.train;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackGraph;
import net.createmod.catnip.data.Couple;
import net.minecraft.world.phys.Vec3;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.world.level.Level;

/**
 * Create marks a train as arrived only when its navigation drives it onto a station, so a train placed beside one with the
 * wrench, or stopped there with the master controller, never counts as present and the station will not disassemble it.
 * Once a train without a destination or running schedule stands still beside a free station, it counts as arrived there,
 * with or without fuel and line power. The master controller bypasses Create's manual departure, so a train that moves
 * off without a destination leaves the station here.
 */
public final class StalledTrainDocking {
    /** How far a carriage may reach past the station block, in blocks. */
    static final double REACH = 2;

    private StalledTrainDocking() { }

    public static void tick(Train train, Level level) {
        if (level.isClientSide) {
            return;
        }
        if (train.speed != 0 && train.navigation.destination == null && train.getCurrentStation() != null && !scheduled(train)) {
            train.leaveStation();
        }
        if (level.getGameTime() % 20 == 0) {
            dock(train);
        }
    }

    /** Whether the train was standing beside a free station and now stands at it. */
    public static boolean dock(Train train) {
        if (!TrainTraction.enabled() || train.derailed || train.graph == null
            || train.speed != 0 || train.navigation.destination != null || train.getCurrentStation() != null
            || scheduled(train)) {
            return false;
        }
        if (TrainTraction.state(train) == null) {
            return false;
        }
        GlobalStation station = besideStation(train);
        if (station == null) {
            return false;
        }
        train.arriveAt(station);
        station.reserveFor(train);
        return true;
    }

    private static boolean scheduled(Train train) {
        return train.runtime.getSchedule() != null && !train.runtime.paused;
    }

    /** A free station whose track point or block is beside one of the train's carriages. */
    static GlobalStation besideStation(Train train) {
        for (GlobalStation station : train.graph.getPoints(EdgePointType.STATION)) {
            if (!free(station, train)) {
                continue;
            }
            // The station block may stand a few blocks off its track, so the point on the track counts as well.
            var block = station.getBlockEntityPos().getCenter();
            var track = trackPoint(train.graph, station);
            for (var carriage : train.carriages) {
                var entity = carriage.anyAvailableEntity();
                if (entity == null || !entity.level().dimension().equals(station.getBlockEntityDimension())) {
                    continue;
                }
                var box = entity.getBoundingBox().inflate(REACH);
                if (box.contains(block) || track != null && box.contains(track)) {
                    return station;
                }
            }
        }
        return null;
    }

    /**
     * Whether no other train holds the station. A holder that left the railway (reassembled or removed) or that neither
     * stands at nor heads for the station is stale.
     */
    static boolean free(GlobalStation station, Train train) {
        var holder = station.getNearestTrain();
        return holder == null || holder == train || Create.RAILWAYS.trains.get(holder.id) != holder
            || holder.getCurrentStation() != station && holder.navigation.destination != station;
    }

    /** Where the station sits on its track, or null when its edge is not in the graph. */
    static Vec3 trackPoint(TrackGraph graph, GlobalStation station) {
        var first = graph.locateNode(station.edgeLocation.getFirst());
        var second = graph.locateNode(station.edgeLocation.getSecond());
        var edge = first == null || second == null ? null : graph.getConnection(Couple.create(first, second));
        if (edge == null || !(edge.getLength() > 0)) {
            return null;
        }
        return edge.getPosition(graph, Math.clamp(station.getLocationOn(edge) / edge.getLength(), 0, 1));
    }
}
