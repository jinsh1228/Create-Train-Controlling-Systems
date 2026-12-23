package net.createtraincontrol.computer;

import net.minecraft.util.RandomSource;

/**
 * The CPU usage of a server rack, once a second, like a real server's: the open apps set how busy it is on average, the
 * usage wanders around that, and now and then a burst of a few seconds takes it higher, also with a single app. The fans follow a smoothed usage, as a real fan controller does, so a short burst does not throw them about. The usage
 * changes neither the app slots nor the work units; only the heat does. All values are provisional.
 */
public final class RackUsage {
    /** Usage of a rack with nothing to do: the system's own background work. */
    static final double IDLE_MIN = .01, IDLE_MAX = .04;
    /** How busy the work keeps the cores between bursts: from this share of its demand up to all of it. */
    static final double ACTIVITY_MIN = .35;
    /** Chance per second that a busy rack starts a burst, its length in seconds and its usage. */
    static final double BURST_CHANCE = .08, BURST_MIN = .5;
    static final int BURST_MIN_SECONDS = 2, BURST_MAX_SECONDS = 6;
    /** The share of the gap the fans' usage closes each second (a time constant of about 6 s). */
    static final double FAN_SMOOTHING = .15;

    private double activity = .7;
    private int burstLeft;
    private double burstLevel;
    private double usage, fan;

    /**
     * Moves one second on.
     *
     * @param apps the share of the processing slots the open apps take, 0 to 1
     */
    public void second(double apps, RandomSource random) {
        double demand = Math.clamp(apps, 0, 1);
        activity = Math.clamp(activity + (random.nextDouble() - .5) * .3 + (.7 - activity) * .2, ACTIVITY_MIN, 1);
        double idle = IDLE_MIN + random.nextDouble() * (IDLE_MAX - IDLE_MIN);
        double now = idle + demand * activity;
        if (burstLeft > 0) {
            burstLeft--;
        } else if (demand > 0 && random.nextDouble() < BURST_CHANCE) {
            burstLeft = BURST_MIN_SECONDS + random.nextInt(BURST_MAX_SECONDS - BURST_MIN_SECONDS + 1) - 1;
            burstLevel = BURST_MIN + random.nextDouble() * (1 - BURST_MIN);
        } else {
            burstLevel = 0;
        }
        if (burstLevel > 0) {
            now = Math.max(now, burstLevel + (random.nextDouble() - .5) * .06);
        }
        usage = Math.clamp(now, 0, 1);
        fan += (usage - fan) * FAN_SMOOTHING;
    }

    /** The CPU usage in this second, 0 to 1. */
    public double usage() {
        return usage;
    }

    /** The smoothed usage the fans follow, 0 to 1. */
    public double fan() {
        return fan;
    }
}
