package net.createtraincontrol.lcd;

import java.util.Set;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.LegacyIds;

/** The bundled train screens. They were create_frontier_science screens before this mod took them over. */
public final class TrainScreens {
    public static final Set<String> BUNDLED = Set.of("welcome", "telemetry", "images", "keihin_tohoku", "west_vision", "departures",
        "jre_led_departures", "jre_lcd_departures", "jrw_led_departures", "jre_led_platform_departures", "clock");

    private TrainScreens() { }

    /** The id a saved screen reference uses now: old CFS ids of the bundled train screens point at this mod's copies. */
    public static String current(String screen) {
        String prefix = LegacyIds.FRONTIER + ":";
        if (screen != null && screen.startsWith(prefix) && BUNDLED.contains(screen.substring(prefix.length()))) {
            return CreateTrainControl.MOD_ID + ":" + screen.substring(prefix.length());
        }
        return screen;
    }
}
