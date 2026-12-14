package net.createtraincontrol.train;

import com.simibubi.create.content.trains.entity.Train;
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

    /** A free station whose block is beside one of the train's carriages. */
    static GlobalStation besideStation(Train train) {
        for (GlobalStation station : train.graph.getPoints(EdgePointType.STATION)) {
            var holder = station.getNearestTrain();
            if (holder != null && holder != train) {
                continue;
            }
            var block = station.getBlockEntityPos().getCenter();
            for (var carriage : train.carriages) {
                var entity = carriage.anyAvailableEntity();
                if (entity != null && entity.level().dimension().equals(station.getBlockEntityDimension())
                    && entity.getBoundingBox().inflate(REACH).contains(block)) {
                    return station;
                }
            }
        }
        return null;
    }
}
