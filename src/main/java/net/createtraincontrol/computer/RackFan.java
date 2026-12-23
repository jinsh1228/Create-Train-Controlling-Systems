package net.createtraincontrol.computer;

/**
 * How hard the fans of a server rack run: the higher of the level its processing load asks for (the share of its work units the jobs
 * use, {@link ComputeBudget}) and the level its temperature asks for ({@link RackCooling}), like a server whose fans follow both the
 * CPU load and the heat. All values are provisional.
 */
public final class RackFan {
    public enum Level { IDLE, MEDIUM, HIGH }

    /** The temperatures from which the fans run at the medium and the high level. */
    public static final double MEDIUM_CELSIUS = 45, HIGH_CELSIUS = 60;
    /** The fans slow down to a lower level only this far below the temperature that raised them, so they do not flutter between levels. */
    public static final double MARGIN = 3;
    /** The loads, as a share of the rack's work units, from which the fans run at the medium and the high level, and their margin. */
    public static final double MEDIUM_LOAD = .3, HIGH_LOAD = .7, LOAD_MARGIN = .1;

    private RackFan() { }

    /** The level for a temperature and a load from 0 to 1; it falls only once both are a margin below what raised it. */
    public static Level level(double celsius, double load, Level current) {
        Level wanted = higher(pick(celsius, MEDIUM_CELSIUS, HIGH_CELSIUS, 0), pick(load, MEDIUM_LOAD, HIGH_LOAD, 0));
        if (wanted.ordinal() >= current.ordinal()) {
            return wanted;
        }
        Level settled = higher(pick(celsius, MEDIUM_CELSIUS, HIGH_CELSIUS, MARGIN), pick(load, MEDIUM_LOAD, HIGH_LOAD, LOAD_MARGIN));
        return settled.ordinal() < current.ordinal() ? settled : current;
    }

    private static Level higher(Level a, Level b) {
        return a.ordinal() >= b.ordinal() ? a : b;
    }

    private static Level pick(double value, double medium, double high, double margin) {
        if (value >= high - margin) {
            return Level.HIGH;
        }
        return value >= medium - margin ? Level.MEDIUM : Level.IDLE;
    }
}
