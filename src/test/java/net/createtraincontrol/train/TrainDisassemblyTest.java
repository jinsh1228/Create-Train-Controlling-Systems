package net.createtraincontrol.train;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** Which end of a train Create lays out at the station, and how far past the stop it stands. */
class TrainDisassemblyTest {
    private static final Vec3 STOP = new Vec3(10.5, 64, 20.5);

    @Test
    void frontAtTheStopIsForwardInPlace() {
        assertEquals(new TrainDisassembly.Layout(false, 0),
            TrainDisassembly.layout(STOP, STOP.add(0, 0, .2), STOP.add(0, 0, 30), Direction.SOUTH));
    }

    @Test
    void backAtTheStopIsBackwards() {
        assertEquals(new TrainDisassembly.Layout(true, 0),
            TrainDisassembly.layout(STOP, STOP.add(30, 0, 0), STOP.add(-.3, 0, 0), Direction.EAST));
    }

    @Test
    void anEndShortOfTheStopShiftsTheLayout() {
        assertEquals(new TrainDisassembly.Layout(false, 2),
            TrainDisassembly.layout(STOP, STOP.add(0, 0, -2.1), STOP.add(0, 0, -30), Direction.NORTH));
    }

    @Test
    void aTrainFarOffOrOnTheOtherSideIsLeftToCreate() {
        assertNull(TrainDisassembly.layout(STOP, STOP.add(0, 0, 12), STOP.add(0, 0, 40), Direction.SOUTH));
        assertNull(TrainDisassembly.layout(STOP, STOP.add(0, 0, 1), STOP.add(0, 0, -29), Direction.SOUTH));
    }
}
