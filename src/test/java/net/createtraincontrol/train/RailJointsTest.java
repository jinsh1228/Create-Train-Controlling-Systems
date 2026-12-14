package net.createtraincontrol.train;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

class RailJointsTest {
    @Test
    void jointsAreTwentyFiveBlocksApart() {
        assertArrayEquals(new double[] {0.5}, RailJoints.crossed(24.0, 25.5), 1e-9);
        assertArrayEquals(new double[] {26.0, 1.0}, RailJoints.crossed(24.0, 51.0), 1e-9);
        assertArrayEquals(new double[0], RailJoints.crossed(26.0, 49.0), 1e-9);
    }

    @Test
    void backwardAndNegativePositionsWork() {
        assertArrayEquals(new double[] {0.5}, RailJoints.crossed(51.0, 49.5), 1e-9);
        assertArrayEquals(new double[] {1.0}, RailJoints.crossed(-24.0, -26.0), 1e-9);
        assertArrayEquals(new double[] {2.0}, RailJoints.crossed(-1.0, 2.0), 1e-9);
    }

    @Test
    void noMovementIsNoJoint() {
        assertArrayEquals(new double[0], RailJoints.crossed(10.0, 10.0), 1e-9);
    }
}
