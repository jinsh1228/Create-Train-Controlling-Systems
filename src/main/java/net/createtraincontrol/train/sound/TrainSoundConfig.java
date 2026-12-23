package net.createtraincontrol.train.sound;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class TrainSoundConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.BooleanValue EXTERIOR;
    public static final ModConfigSpec.DoubleValue VOLUME;
    public static final ModConfigSpec.IntValue VOICES;
    public static final ModConfigSpec.DoubleValue MOTOR_VOLUME;
    public static final ModConfigSpec.IntValue RANGE;
    public static final ModConfigSpec.BooleanValue PWM_MOTOR;

    static {
        var builder = new ModConfigSpec.Builder();
        builder.push("vvvf");
        ENABLED = builder.comment("Use this mod's VVVF synthesis for its drives; otherwise use their previous CEE sounds. Rejoin the world after changing this setting.")
            .define("enabled", true);
        VOLUME = builder.defineInRange("volume", .5, 0, 1);
        MOTOR_VOLUME = builder.comment("Relative level of the additional rotation and gear whine; 0 disables only this layer.").defineInRange("motorVolume", .35, 0, 1);
        VOICES = builder.comment("Maximum simultaneous VVVF streams, including fading voices. Reserve half of Minecraft's usual eight streaming channels for other audio.")
            .defineInRange("voices", 4, 1, 4);
        RANGE = builder.defineInRange("range", 96, 16, 192);
        PWM_MOTOR = builder.comment("Use refined 2/3-level PWM and phase current response for GTO and IGBT; false uses v0.16 common PWM. Rejoin after changing.")
            .define("pwmMotor", true);
        builder.pop();
        builder.push("running");
        EXTERIOR = builder.comment("Trackside running sound per bogie, nose and wind, and underfloor equipment, after Create: Real Train's E235 audio.")
            .define("exterior", true);
        builder.pop();
        SPEC = builder.build();
    }

    private TrainSoundConfig() { }
}
