package net.createtraincontrol.train;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class TractionConfig {
    private static final double BASE_DIESEL_ENERGY = 14_000;
    private static final double CALIBRATED_DIESEL_ENERGY = 16_700;
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.DoubleValue NOMINAL_VOLTAGE;
    public static final ModConfigSpec.DoubleValue MASS_UNIT_KG;
    public static final ModConfigSpec.DoubleValue FALLBACK_BLOCK_KG;
    public static final ModConfigSpec.DoubleValue HULL_PLATE_METERS;
    public static final ModConfigSpec.DoubleValue DIESEL_ENERGY;
    public static final ModConfigSpec.DoubleValue BRAKE_BOGEY_KG;
    public static final ModConfigSpec.BooleanValue BATTERY_ASSIST;

    static {
        var builder = new ModConfigSpec.Builder();
        builder.push("traction");
        ENABLED = builder.comment("Require real electric or diesel traction for all Create trains. Disable when another mod owns train physics.")
            .define("enabled", true);
        NOMINAL_VOLTAGE = builder.comment("Nominal CEE catenary voltage in volts.").defineInRange("nominalVoltage", 3000d, 24d, 100_000d);
        MASS_UNIT_KG = builder.comment("Gameplay conversion of one Sable kpg to train kilograms, captured at assembly. Not a physical unit conversion.")
            .defineInRange("kilogramsPerSableUnit", 1000d, 1d, 100_000d);
        FALLBACK_BLOCK_KG = builder.comment("Solid full block mass without Sable for materials that have no known density. Shape and the hull plate scale it; captured at assembly.")
            .defineInRange("fallbackBlockKilograms", 1000d, 1d, 100_000d);
        HULL_PLATE_METERS = builder.comment("Real plate thickness that a one-block-thick body wall stands for. Body blocks are scaled by this over 1 m; bogeys and underfloor machines keep fixed masses.")
            .defineInRange("hullPlateMeters", .01d, .0001d, 1d);
        DIESEL_ENERGY = builder.comment("Base energy per mB of diesel before fuel-economy calibration. Higher values reduce consumption.")
            .defineInRange("dieselJoulesPerMb", BASE_DIESEL_ENERGY, 100d, 100_000d);
        BRAKE_BOGEY_KG = builder.comment("Train mass per bogey that the brakes can still stop at the full rate. Heavier trains brake proportionally weaker, down to 60%.")
            .defineInRange("brakeBogeyLoadKilograms", 32_000d, 1000d, 10_000_000d);
        BATTERY_ASSIST = builder.comment("Let onboard accumulators make up the drive the catenary cannot supply while its voltage is low.")
            .define("batteryAssist", true);
        builder.pop();
        SPEC = builder.build();
    }

    private TractionConfig() { }

    static double dieselJoulesPerMb() {
        return DIESEL_ENERGY.get() * (CALIBRATED_DIESEL_ENERGY / BASE_DIESEL_ENERGY);
    }
}
