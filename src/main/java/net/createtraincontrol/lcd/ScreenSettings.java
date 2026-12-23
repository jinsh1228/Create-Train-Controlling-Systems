package net.createtraincontrol.lcd;

import net.createtraincontrol.screen.DisplayContent;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.createtraincontrol.lcd.train.StationTarget;
import net.minecraft.resources.ResourceLocation;

import java.util.Set;

/**
 * Settings ordinary players may change on the bundled information screens: the station of a departure board, and on
 * the JR East style boards the signage Railways Navigator cannot supply (the platform's line name, English name, symbol
 * and colour, the direction, English names and numbers of stations, English names of train types). The departures
 * themselves always come from Navigator; other data needs operator permission. The signed boards also take fonts from
 * resource packs and a platform number, and the split boards can show only their header or only their LED rows.
 */
public final class ScreenSettings {
    /** Departure boards: they show a station's departures and take a station from the designer or a Display Link. */
    public static final Set<String> STATION_BOARDS =
            Set.of(
                    "create_train_controlling_systems:departures",
                    "create_train_controlling_systems:jre_led_departures",
                    "create_train_controlling_systems:jre_lcd_departures",
                    "create_train_controlling_systems:jrw_led_departures",
                    "create_train_controlling_systems:jre_led_platform_departures",
                    "create_train_controlling_systems:nankai_lcd_departures",
                    "create_train_controlling_systems:hanshin_lcd_departures",
                    "create_train_controlling_systems:nankai_lcd_concourse",
                    "create_train_controlling_systems:osaka_metro_lcd_departures");
    /** Boards whose header signage (line name and symbol, direction) the player may write in the designer. */
    public static final Set<String> SIGNED_BOARDS =
            Set.of("create_train_controlling_systems:jre_led_departures", "create_train_controlling_systems:jre_lcd_departures",
                    "create_train_controlling_systems:jrw_led_departures", "create_train_controlling_systems:jre_led_platform_departures",
                    "create_train_controlling_systems:nankai_lcd_departures",
                    "create_train_controlling_systems:hanshin_lcd_departures",
                    "create_train_controlling_systems:nankai_lcd_concourse",
                    "create_train_controlling_systems:osaka_metro_lcd_departures");
    /** Longest signage text, in characters. */
    public static final int MAX_SIGN = 64;
    /** Longest line symbol, in characters. */
    public static final int MAX_LETTER = 4;
    /** Longest station number, in characters. */
    public static final int MAX_NUMBER = 8;
    /** Stations and train types a board may name. */
    public static final int MAX_STATIONS = 32;
    public static final int MAX_SERVICES = 16;
    /** Through-line symbols beside the line symbol. */
    public static final int MAX_THROUGH = 8;
    /** The signage keys of a signed board's settings; a board's station is not signage. */
    public static final Set<String> SIGNAGE = Set.of("line", "direction", "directionEn", "platform", "stations", "services", "through", "fonts");
    /** The parts of a signed board a font can be chosen for: the header in Japanese and in English, and the rows. */
    public static final Set<String> FONT_ROLES = Set.of("heading", "headingEn", "rows");
    /** Boards whose header and LED rows can be shown on separate displays, the header printed on the mount. */
    public static final Set<String> SPLIT_BOARDS = Set.of("create_train_controlling_systems:jrw_led_departures", "create_train_controlling_systems:jre_led_platform_departures");
    public static final Set<String> PARTS = Set.of("sign", "led");
    /** Boards that list as many departures as the player sets ({@code "rows"}), for large displays. */
    public static final Set<String> LIST_BOARDS = Set.of("create_train_controlling_systems:nankai_lcd_concourse");
    public static final int MIN_ROWS = 4;
    public static final int MAX_ROWS = 20;
    private static final Set<String> SCREENS =
            Set.of(
                    "create_train_controlling_systems:welcome",
                    "create_train_controlling_systems:keihin_tohoku",
                    "create_train_controlling_systems:west_vision",
                    "create_train_controlling_systems:departures",
                    "create_train_controlling_systems:jre_led_departures",
                    "create_train_controlling_systems:jre_lcd_departures",
                    "create_train_controlling_systems:jrw_led_departures",
                    "create_train_controlling_systems:jre_led_platform_departures",
                    "create_train_controlling_systems:nankai_lcd_departures",
                    "create_train_controlling_systems:hanshin_lcd_departures",
                    "create_train_controlling_systems:nankai_lcd_concourse",
                    "create_train_controlling_systems:osaka_metro_lcd_departures");

    private ScreenSettings() {}

    public static boolean valid(DisplayContent content) {
        if (StationSign.supports(content.screen())) {
            return StationSign.valid(JsonParser.parseString(content.data()).getAsJsonObject());
        }
        if (!SCREENS.contains(content.screen())) return false;
        JsonObject data = JsonParser.parseString(content.data()).getAsJsonObject();
        boolean signed = SIGNED_BOARDS.contains(content.screen());
        for (var entry : data.entrySet()) {
            boolean allowed = switch (entry.getKey()) {
                case "station" -> entry.getValue().isJsonObject()
                        && Set.of("kind", "value", "platform").containsAll(entry.getValue().getAsJsonObject().keySet())
                        && StationTarget.read(content.data()) != null;
                case "direction", "directionEn" -> signed && sign(entry.getValue(), MAX_SIGN);
                case "platform" -> signed && sign(entry.getValue(), MAX_NUMBER);
                case "line" -> signed && line(entry.getValue());
                case "stations" -> signed && list(entry.getValue(), MAX_STATIONS, "name", "en", "number");
                case "services" -> signed && list(entry.getValue(), MAX_SERVICES, "name", "en");
                case "through" -> signed && through(entry.getValue());
                case "fonts" -> signed && fonts(entry.getValue());
                case "part" -> SPLIT_BOARDS.contains(content.screen()) && entry.getValue().isJsonPrimitive()
                        && PARTS.contains(entry.getValue().getAsString());
                case "rows" -> LIST_BOARDS.contains(content.screen()) && entry.getValue().isJsonPrimitive()
                        && entry.getValue().getAsJsonPrimitive().isNumber()
                        && entry.getValue().getAsDouble() == entry.getValue().getAsInt()
                        && entry.getValue().getAsInt() >= MIN_ROWS && entry.getValue().getAsInt() <= MAX_ROWS;
                default -> false;
            };
            if (!allowed) return false;
        }
        return true;
    }

    private static boolean line(JsonElement value) {
        if (!value.isJsonObject() || value.getAsJsonObject().isEmpty()) return false;
        for (var entry : value.getAsJsonObject().entrySet()) {
            boolean allowed = switch (entry.getKey()) {
                case "name", "en" -> sign(entry.getValue(), MAX_SIGN);
                case "letter" -> sign(entry.getValue(), MAX_LETTER);
                case "color" -> color(entry.getValue());
                default -> false;
            };
            if (!allowed) return false;
        }
        return true;
    }

    /** A font from a resource pack for some of {@link #FONT_ROLES}, by ID such as {@code mypack:maru_gothic}. */
    private static boolean fonts(JsonElement value) {
        if (!value.isJsonObject() || value.getAsJsonObject().isEmpty()) return false;
        for (var entry : value.getAsJsonObject().entrySet()) {
            if (!FONT_ROLES.contains(entry.getKey()) || !sign(entry.getValue(), DisplayContent.MAX_ID)
                    || ResourceLocation.tryParse(entry.getValue().getAsString()) == null) return false;
        }
        return true;
    }

    private static boolean color(JsonElement value) {
        return value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                && value.getAsString().matches("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?");
    }

    /** Up to {@link #MAX_THROUGH} through-line symbols, each a letter with an optional colour. */
    private static boolean through(JsonElement value) {
        if (!value.isJsonArray() || value.getAsJsonArray().isEmpty() || value.getAsJsonArray().size() > MAX_THROUGH) return false;
        for (var item : value.getAsJsonArray()) {
            if (!item.isJsonObject() || !item.getAsJsonObject().has("letter")) return false;
            for (var entry : item.getAsJsonObject().entrySet()) {
                boolean allowed = switch (entry.getKey()) {
                    case "letter" -> sign(entry.getValue(), MAX_LETTER);
                    case "color" -> color(entry.getValue());
                    default -> false;
                };
                if (!allowed) return false;
            }
        }
        return true;
    }

    /** Up to {@code max} objects, each with a name and only the given keys, all signage text. */
    private static boolean list(JsonElement value, int max, String... keys) {
        if (!value.isJsonArray() || value.getAsJsonArray().isEmpty() || value.getAsJsonArray().size() > max) return false;
        var allowed = Set.of(keys);
        for (var item : value.getAsJsonArray()) {
            if (!item.isJsonObject() || !item.getAsJsonObject().has("name")) return false;
            for (var entry : item.getAsJsonObject().entrySet()) {
                if (!allowed.contains(entry.getKey())
                        || !sign(entry.getValue(), entry.getKey().equals("number") ? MAX_NUMBER : MAX_SIGN)) return false;
            }
        }
        return true;
    }

    /** A non-blank single-line string of at most {@code max} characters. */
    public static boolean sign(JsonElement value, int max) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return false;
        String text = value.getAsString();
        return !text.isBlank() && text.codePointCount(0, text.length()) <= max && text.codePoints().noneMatch(Character::isISOControl);
    }
}
