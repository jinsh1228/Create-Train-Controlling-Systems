package net.createtraincontrol.train;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

class RailJointsTest {
    @Test
    void forwardCrossingReportsDistancePastTheJoint() {
        assertArrayEquals(new double[] {0.5}, RailJoints.crossed(24.0, 25.5, 100), 1e-9);
        assertArrayEquals(new double[] {26.0, 1.0}, RailJoints.crossed(24.0, 51.0, 100), 1e-9);
    }

    @Test
    void backwardCrossingWorksTheSame() {
        assertArrayEquals(new double[] {0.5}, RailJoints.crossed(51.0, 49.5, 100), 1e-9);
    }

    @Test
    void nodesAndNoMovementAreNotJoints() {
        assertArrayEquals(new double[0], RailJoints.crossed(0.0, 3.0, 100), 1e-9);
        assertArrayEquals(new double[0], RailJoints.crossed(3.0, 0.0, 100), 1e-9);
        assertArrayEquals(new double[0], RailJoints.crossed(10.0, 10.0, 100), 1e-9);
        // The joint at 25 falls on the far node of a 25.5 block edge; the node sounds instead.
        assertArrayEquals(new double[0], RailJoints.crossed(20.0, 25.2, 25.5), 1e-9);
    }
}
