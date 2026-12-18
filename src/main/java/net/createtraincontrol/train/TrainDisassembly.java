package net.createtraincontrol.train;

import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * Create lays a disassembled train out from the station: the end that stopped there one block past it, the rest along
 * the station's assembly direction, in the order {@code currentlyBackwards} says. Only its own navigation sets that flag
 * and stops the end exactly at the station, so a train driven in with the master controller, the other end first, or
 * docked a little off the stop came apart in the wrong order or place. Before it does, the flag and the start are taken
 * from where the train stands.
 */
public final class TrainDisassembly {
    /** How far from the stop an end may stand and still be laid out where it stands, in blocks. */
    static final double REACH = 8;

    private TrainDisassembly() { }

    /** Which end stands at the station and how many blocks along {@code direction} it stands past the stop. */
    public record Layout(boolean backwards, int shift) { }

    /** Sets {@code currentlyBackwards} from the train and returns the position Create should lay it out from. */
    public static BlockPos prepare(Train train, Direction direction, BlockPos pos) {
        var station = train.getCurrentStation();
        if (train.graph == null || station == null || train.carriages.isEmpty()) {
            return pos;
        }
        Vec3 stop = StalledTrainDocking.trackPoint(train.graph, station);
        if (stop == null) {
            return pos;
        }
        Layout layout;
        try {
            layout = layout(stop, train.carriages.getFirst().getLeadingPoint().getPosition(train.graph),
                train.carriages.getLast().getTrailingPoint().getPosition(train.graph), direction);
        } catch (RuntimeException e) {
            return pos;
        }
        if (layout == null) {
            return pos;
        }
        train.currentlyBackwards = layout.backwards();
        return pos.relative(direction, layout.shift());
    }

    /**
     * The end nearer the stop is the one Create lays out at the station: the back (the last carriage's trailing end)
     * means backwards. Null when neither end is near the stop, or the train lies on the far side of it.
     */
    static Layout layout(Vec3 stop, Vec3 front, Vec3 back, Direction direction) {
        Vec3 along = Vec3.atLowerCornerOf(direction.getNormal());
        double frontAt = front.subtract(stop).dot(along);
        double backAt = back.subtract(stop).dot(along);
        boolean backwards = Math.abs(backAt) < Math.abs(frontAt);
        double end = backwards ? backAt : frontAt;
        double other = backwards ? frontAt : backAt;
        if (Math.abs(end) > REACH || other < end) {
            return null;
        }
        return new Layout(backwards, (int)Math.round(end));
    }
}
