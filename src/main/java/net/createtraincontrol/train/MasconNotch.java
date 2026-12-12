package net.createtraincontrol.train;

import java.util.List;

/** One handle: EB, B8..B1, N, P1..P5. */
public final class MasconNotch {
    public static final int EMERGENCY = -9;
    /** Game values: B8 is regeneration plus air and is stronger than the air-only EB. */
    public static final double SERVICE_MAX = 5.0;
    public static final double EMERGENCY_KMH_S = 4.5;
    public static final List<Integer> ZUIKI_SWITCH = List.of(0, 5, 19, 32, 46, 60, 73, 87, 101, 128, 159, 183, 206, 230, 255);

    private MasconNotch() { }

    public static boolean valid(int notch) {
        return notch >= EMERGENCY && notch <= 5;
    }

    public static String label(int notch) {
        return notch == EMERGENCY ? "EB" : notch == 0 ? "N" : notch > 0 ? "P" + notch : "B" + -notch;
    }

    /**
     * Name of the recorded handle sound for a move between two notches, or null when the handle stays put.
     * Reaching EB, N or P5 has its own sound; the names are the keys of CTTrains.HANDLE.
     */
    public static String handleSound(int from, int to) {
        if (from == to) {
            return null;
        }
        if (to < 0 || to == 0 && from < 0) {
            return to == EMERGENCY ? "brake_max" : to == 0 ? "brake_min" : to < from ? "brake_apply" : "brake_release";
        }
        return to == 5 ? "power_max" : to == 0 ? "power_min" : to > from ? "power_up" : "power_down";
    }

    /**
     * Notch after one more step in the direction of a held key (+1 toward power, -1 toward brake). A held key stops at N and at
     * P5, goes no further than B8, and never moves the handle out of N or EB; those take a fresh press.
     */
    public static int hold(int notch, int direction) {
        boolean stops = notch == 0 || notch == EMERGENCY || direction > 0 && notch == 5 || direction < 0 && notch == -8;
        return stops ? notch : notch + Integer.signum(direction);
    }

    /** Whether a key down for this many ticks steps again: once the delay has passed, then every interval. An interval of 0 never repeats. */
    public static boolean repeats(int heldTicks, int delay, int interval) {
        return interval > 0 && heldTicks > delay && (heldTicks - delay - 1) % interval == 0;
    }

    public static double power(int notch) {
        return Math.clamp(notch / 5d, 0, 1);
    }

    public static double brake(int notch) {
        return notch == EMERGENCY ? EMERGENCY_KMH_S / 3.6 / 400 : SERVICE_MAX / 3.6 / 400 * Math.clamp(-notch / 8d, 0, 1);
    }

    /** Unknown axis positions never become an emergency notch by rounding. */
    public static int decode(float axis, List<? extends Number> centers, boolean inverted) {
        if (!Float.isFinite(axis) || axis < -1.001 || axis > 1.001 || centers.size() != 15) {
            return Integer.MIN_VALUE;
        }
        double raw = ((inverted ? -axis : axis) + 1) * 127.5;
        for (int i = 0; i < centers.size(); i++) {
            double center = centers.get(i).doubleValue();
            if (!Double.isFinite(center) || center < 0 || center > 255
                || i > 0 && center - centers.get(i - 1).doubleValue() < 3) {
                return Integer.MIN_VALUE;
            }
        }
        int best = -1;
        double distance = 1.6;
        for (int i = 0; i < centers.size(); i++) {
            double difference = Math.abs(raw - centers.get(i).doubleValue());
            if (difference < distance) {
                distance = difference;
                best = i;
            }
        }
        return best < 0 ? Integer.MIN_VALUE : best - 9;
    }
}
