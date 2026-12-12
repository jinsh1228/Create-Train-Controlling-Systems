package net.createtraincontrol.train;

public enum UnderfloorKind {
    DIESEL("underfloor_diesel_engine", 300_000, 1, 2_000),
    GTO("underfloor_gto_vvvf", 300_000, .80, 1_800),
    IGBT("underfloor_igbt_vvvf", 600_000, .92, 1_200),
    SIC("underfloor_sic_vvvf", 1_000_000, .98, 800),
    /** Cam-switched resistance controller: half the line power heats the starting resistors, and it has no electric brake. */
    RESISTOR("underfloor_resistance_controller", 300_000, .50, 2_500),
    MOTOR("underfloor_motor", 500_000, 1, 600),
    TANK("underfloor_fuel_tank", 0, 1, 500),
    ATS("underfloor_ats", 0, 1, 100),
    BATTERY("underfloor_accumulator", 500_000, 1, 1_000),
    /** Electric air compressor; its draw is TrainAir.COMPRESSOR_WATTS, not a traction rating. */
    COMPRESSOR("underfloor_compressor", 0, 1, 450);

    public final String id;
    public final double watts;
    public final double efficiency;
    /** Machine mass at assembly, not scaled by the hull plate thickness. Game values. */
    public final double kilograms;

    UnderfloorKind(String id, double watts, double efficiency, double kilograms) {
        this.id = id;
        this.watts = watts;
        this.efficiency = efficiency;
        this.kilograms = kilograms;
    }
}
