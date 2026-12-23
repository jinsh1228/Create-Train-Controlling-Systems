package net.createtraincontrol.lcd;

import net.minecraft.network.chat.Component;

import java.util.List;

public final class ScreenCatalog {
    public static final List<Entry> ENTRIES =
            List.of(
                    new Entry("create_real_trains:welcome", "onboard", "welcome"),
                    new Entry("create_real_trains:keihin_tohoku", "onboard", "keihin_tohoku"),
                    new Entry("create_real_trains:west_vision", "onboard", "west_vision"),
                    new Entry("create_real_trains:departures", "station", "departures"),
                    new Entry("create_real_trains:jre_led_departures", "station", "jre_led_departures"),
                    new Entry("create_real_trains:jre_lcd_departures", "station", "jre_lcd_departures"),
                    new Entry("create_real_trains:jrw_led_departures", "station", "jrw_led_departures"),
                    new Entry("create_real_trains:jre_led_platform_departures", "station", "jre_led_platform_departures"),
                    new Entry("create_real_trains:nankai_lcd_departures", "station", "nankai_lcd_departures"),
                    new Entry("create_real_trains:hanshin_lcd_departures", "station", "hanshin_lcd_departures"),
                    new Entry("create_real_trains:nankai_lcd_concourse", "station", "nankai_lcd_concourse"),
                    new Entry("create_real_trains:osaka_metro_lcd_departures", "station", "osaka_metro_lcd_departures"),
                    new Entry(StationSign.NANKAI, "station_sign", "nankai_station_sign"),
                    new Entry("create_real_trains:telemetry", "utility", "telemetry"),
                    new Entry("create_real_trains:images", "utility", "images"),
                    new Entry("create_real_trains:clock", "utility", "clock"));

    private ScreenCatalog() {}

    public static Entry find(String id) {
        return ENTRIES.stream().filter(entry -> entry.id().equals(id)).findFirst().orElse(null);
    }

    public static Component label(String key) {
        return Component.translatable("create_real_trains.lcd.catalog." + key);
    }

    public record Entry(String id, String group, String key) {
        public Component name() { return label(key); }
        public Component description() { return label(key + ".description"); }
    }
}
