package net.createtraincontrol.screen;

import com.google.gson.JsonObject;

import java.time.ZonedDateTime;
import java.util.Locale;

public record ClockSnapshot(String source, int hour, int minute, int second, Long navigatorTicks, String timeZone) {
    public static ClockSnapshot pc(ZonedDateTime now) {
        return new ClockSnapshot("pc", now.getHour(), now.getMinute(), now.getSecond(), null, now.getZone().getId());
    }

    /** The world's time of day, as a clock reads it: a day of 24,000 ticks begins at 6:00. */
    public static ClockSnapshot world(long dayTime) {
        long second = Math.floorMod(dayTime + 6000, 24000L) * 18 / 5;
        return new ClockSnapshot("minecraft", (int) (second / 3600), (int) (second / 60 % 60), (int) (second % 60), null, null);
    }

    public String json() {
        var result = new JsonObject();
        result.addProperty("source", source);
        result.addProperty("hour", hour);
        result.addProperty("minute", minute);
        result.addProperty("second", second);
        result.addProperty("text", String.format(Locale.ROOT, "%02d:%02d:%02d", hour, minute, second));
        result.addProperty("navigatorTicks", navigatorTicks);
        result.addProperty("timeZone", timeZone);
        return result.toString();
    }
}
