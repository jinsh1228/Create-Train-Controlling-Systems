package net.createtraincontrol.train;

import java.util.Arrays;

/**
 * Where rail joints lie along one track edge, for the joint sounds. Joints sit at every graph node and every
 * {@link #SPACING} blocks between nodes, measured from the edge's first node. Plain arithmetic so it can be unit tested.
 */
public final class RailJoints {
    /** Standard 25 m rail. */
    public static final double SPACING = 25;
    /** A joint closer than this to the far node is left to the node, so one rail end does not sound twice. */
    private static final double NODE_MARGIN = 1;
    private static final int MAX = 4;

    private RailJoints() {
    }

    /**
     * How far past each joint between the nodes a wheel is after moving from {@code from} to {@code to} on an edge of
     * {@code length}. Earliest crossing first; at most four, since a tick never covers more track at train speeds.
     */
    public static double[] crossed(double from, double to, double length) {
        if (from == to) {
            return new double[0];
        }
        boolean forward = to > from;
        int first = forward ? (int) Math.floor(from / SPACING) + 1 : (int) Math.ceil(from / SPACING) - 1;
        int last = forward ? (int) Math.floor(to / SPACING) : (int) Math.ceil(to / SPACING);
        int step = forward ? 1 : -1;
        double[] out = new double[MAX];
        int count = 0;
        for (int k = first; forward ? k <= last : k >= last; k += step) {
            double joint = k * SPACING;
            if (k >= 1 && joint <= length - NODE_MARGIN && count < MAX) {
                out[count++] = Math.abs(to - joint);
            }
        }
        return Arrays.copyOf(out, count);
    }
}
