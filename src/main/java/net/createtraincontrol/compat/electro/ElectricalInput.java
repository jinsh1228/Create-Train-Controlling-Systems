package net.createtraincontrol.compat.electro;

/** A CEE solution is valid for this tick and its immediate successor, at the solved resistance. */
public final class ElectricalInput {
    private volatile double squared, solvedResistance;
    private volatile long suppliedAt = Long.MIN_VALUE;

    public void supply(long time, double resistance, double voltageSquared) {
        solvedResistance = Double.isFinite(resistance) ? Math.max(0, resistance) : 0;
        squared = Double.isFinite(voltageSquared) ? Math.max(0, voltageSquared) : 0;
        suppliedAt = time;
    }

    public double watts(long time) {
        return suppliedAt >= time - 1 && suppliedAt <= time && solvedResistance > 0 ? squared / solvedResistance : 0;
    }

    public double volts(long time) {
        return suppliedAt >= time - 1 && suppliedAt <= time ? Math.sqrt(squared) : 0;
    }
}
