package net.createtraincontrol.train;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.world.level.Level;

/**
 * A train with no fuel and no line power cannot drive itself onto a station, so Create never marks it as arrived and the station
 * will not disassemble it. Once such a train stands still beside a station (usually after a wrench relocation), it counts as
 * arrived there. A train that can still move approaches as usual.
 */
public final class StalledTrainDocking {
    /** How far a carriage may reach past the station block, in blocks. */
    static final double REACH = 2;

    private StalledTrainDocking() { }

    public static void tick(Train train, Level level) {
        if (!level.isClientSide && level.getGameTime() % 20 == 0) {
            dock(train);
        }
    }

    /** Whether the train was stalled beside a free station and now stands at it. */
    public static boolean dock(Train train) {
        if (!TrainTraction.enabled() || train.derailed || train.graph == null
            || train.speed != 0 || train.navigation.destination != null || train.getCurrentStation() != null
            || train.runtime.getSchedule() != null && !train.runtime.paused) {
            return false;
        }
        var state = TrainTraction.state(train);
        if (state == null || state.potentialWatts > 0) {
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
