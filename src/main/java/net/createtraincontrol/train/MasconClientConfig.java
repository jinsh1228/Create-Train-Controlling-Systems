package net.createtraincontrol.train;

import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class MasconClientConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.BooleanValue TASC;
    public static final ModConfigSpec.BooleanValue ZUIKI;
    public static final ModConfigSpec.IntValue JOYSTICK;
    public static final ModConfigSpec.IntValue AXIS;
    public static final ModConfigSpec.BooleanValue INVERT;
    public static final ModConfigSpec.IntValue DOOR_BUTTON;
    public static final ModConfigSpec.ConfigValue<List<? extends Integer>> CENTERS;
    public static final ModConfigSpec.DoubleValue HUD_SCALE;
    public static final ModConfigSpec.DoubleValue HANDLE_VOLUME;
    public static final ModConfigSpec.DoubleValue ATS_VOLUME;
    public static final ModConfigSpec.IntValue HOLD_DELAY;
    public static final ModConfigSpec.IntValue HOLD_INTERVAL;

    static {
        var builder = new ModConfigSpec.Builder();
        ENABLED = builder.comment("Use P1-P5 / N / B1-B8 / EB while driving Create trains. Automatic schedules are unchanged.").define("enabled", true);
        TASC = builder.comment("Allow Create's held jump key station approach assistance. Toggle with the TASC key binding.").define("tasc", true);
        HUD_SCALE = builder.defineInRange("hudScale", 1d, .5, 2);
        HANDLE_VOLUME = builder.comment("Level of the recorded handle sounds the driver hears when moving the notch or the reverser; 0 turns them off.")
            .defineInRange("handleVolume", .7, 0, 1);
        ATS_VOLUME = builder.comment("Level of the bell the driver hears when ATS applies or lets go of the brake; 0 turns it off.")
            .defineInRange("atsVolume", .7, 0, 1);
        HOLD_DELAY = builder.comment("Ticks the power or brake key must stay down before the handle keeps moving by itself.")
            .defineInRange("holdDelayTicks", 8, 1, 40);
        HOLD_INTERVAL = builder.comment("Ticks between the steps of a held power or brake key; 0 moves one notch per press only.")
            .defineInRange("holdIntervalTicks", 3, 0, 20);
        builder.push("zuiki");
        ZUIKI = builder.define("enabled", true);
        JOYSTICK = builder.comment("GLFW joystick slot 0..15; -1 auto-detects ZUIKI/MasCon names. Select explicitly for adapters.")
            .defineInRange("joystick", -1, -1, 15);
        AXIS = builder.comment("Zero-based raw GLFW axis. Switch controllers normally expose the handle as axis 1; OS/adapters may differ.")
            .defineInRange("axis", 1, 0, 31);
        INVERT = builder.define("invertAxis", false);
        DOOR_BUTTON = builder.comment("Zero-based raw GLFW button that opens and closes the doors; -1 leaves it to the door key. "
            + "/cfsmascon devices lists the buttons held down, /cfsmascon door <button> saves one.")
            .defineInRange("doorButton", -1, -1, 63);
        CENTERS = builder.comment("15 unsigned 0..255 centers in EB,B8..B1,N,P1..P5 order. F8 captures each detent in game.")
            .defineList("notchCenters", MasconNotch.ZUIKI_SWITCH, value -> value instanceof Integer n && n >= 0 && n <= 255);
        builder.pop();
        SPEC = builder.build();
    }

    private MasconClientConfig() { }
}
