package net.createtraincontrol.compat.electro;

/** A machine that is one resistance between the two terminals of its block in the Electro Energetics circuit. */
public interface ResistiveLoad {
    /** Resistance in ohms, or 0 while the machine is disconnected from the circuit. */
    double ohms();

    /** Square of the voltage across the terminals from the last circuit solution. */
    void setVoltageSquared(double value);

    default void acceptSolution(double resistance, double voltageSquared) {
        setVoltageSquared(voltageSquared);
    }
}
