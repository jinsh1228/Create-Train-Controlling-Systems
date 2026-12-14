package net.createtraincontrol.train;

import java.util.Arrays;

/**
 * Virtual rail joints every {@link #SPACING} blocks along a train's travel. A wheel's position is its distance from the
 * train's odometer origin, so every axle of the train strikes the same joints in turn, whatever Create's track nodes are.
 * Plain arithmetic so it can be unit tested.
 */
public final class RailJoints {
    /** Standard Japanese 25 m rail. */
    public static final double SPACING = 25;
    private static final int MAX = 4;

    private RailJoints() {
    }

    /** How far past each joint a wheel is after moving from {@code from} to {@code to}; earliest crossing first. */
    public static double[] crossed(double from, double to) {
        if (from == to) {
            return new double[0];
        }
        boolean forward = to > from;
        double[] out = new double[MAX];
        int count = 0;
        if (forward) {
            for (long k = (long) Math.floor(from / SPACING) + 1; k * SPACING <= to && count < MAX; k++) {
                out[count++] = to - k * SPACING;
            }
        } else {
            for (long k = (long) Math.ceil(from / SPACING) - 1; k * SPACING >= to && count < MAX; k--) {
                out[count++] = k * SPACING - to;
            }
        }
        return Arrays.copyOf(out, count);
    }
}
