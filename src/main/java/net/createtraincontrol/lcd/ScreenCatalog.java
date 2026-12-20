package net.createtraincontrol.lcd;

import net.minecraft.network.chat.Component;

import java.util.List;

public final class ScreenCatalog {
    public static final List<Entry> ENTRIES =
            List.of(
                    new Entry("create_train_controlling_systems:welcome", "onboard", "welcome"),
                    new Entry("create_train_controlling_systems:keihin_tohoku", "onboard", "keihin_tohoku"),
                    new Entry("create_train_controlling_systems:west_vision", "onboard", "west_vision"),
                    new Entry("create_train_controlling_systems:departures", "station", "departures"),
                    new Entry("create_train_controlling_systems:jre_led_departures", "station", "jre_led_departures"),
                    new Entry("create_train_controlling_systems:jre_lcd_departures", "station", "jre_lcd_departures"),
                    new Entry("create_train_controlling_systems:jrw_led_departures", "station", "jrw_led_departures"),
                    new Entry("create_train_controlling_systems:jre_led_platform_departures", "station", "jre_led_platform_departures"),
                    new Entry("create_train_controlling_systems:nankai_lcd_departures", "station", "nankai_lcd_departures"),
                    new Entry("create_train_controlling_systems:hanshin_lcd_departures", "station", "hanshin_lcd_departures"),
                    new Entry("create_train_controlling_systems:nankai_lcd_concourse", "station", "nankai_lcd_concourse"),
                    new Entry("create_train_controlling_systems:osaka_metro_lcd_departures", "station", "osaka_metro_lcd_departures"),
                    new Entry(StationSign.NANKAI, "station_sign", "nankai_station_sign"),
                    new Entry("create_train_controlling_systems:telemetry", "utility", "telemetry"),
                    new Entry("create_train_controlling_systems:images", "utility", "images"),
                    new Entry("create_train_controlling_systems:clock", "utility", "clock"));

    private ScreenCatalog() {}

    public static Entry find(String id) {
        return ENTRIES.stream().filter(entry -> entry.id().equals(id)).findFirst().orElse(null);
    }

    public static Component label(String key) {
        return Component.translatable("create_train_controlling_systems.lcd.catalog." + key);
    }

    public record Entry(String id, String group, String key) {
        public Component name() { return label(key); }
        public Component description() { return label(key + ".description"); }
    }
}
