package net.createtraincontrol.lcd.train;

import com.google.gson.JsonParser;

import java.util.UUID;

public record StationTarget(String kind, String value, String platform) {
    public static final int MAX_NAME = 256;
    public static final int MAX_PLATFORM = 32;
    public static final int MAX_KEY = MAX_NAME + MAX_PLATFORM + 5;

    public StationTarget(String kind, String value) {
        this(kind, value, "");
    }

    public StationTarget {
        if (kind == null || value == null) {
            throw new IllegalArgumentException("Invalid station target");
        }
        if (platform == null || platform.length() > MAX_PLATFORM || platform.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid station platform");
        }
        platform = platform.strip();
        switch (kind) {
            case "name" -> {
                if (value.isBlank() || value.length() > MAX_NAME) {
                    throw new IllegalArgumentException("Invalid station name");
                }
            }
            case "tag" -> value = UUID.fromString(value).toString();
            default -> throw new IllegalArgumentException("Invalid station target kind");
        }
    }

    public String key() {
        String prefix = kind.equals("name") ? "n:" : "t:";
        return !platform.isEmpty() ? prefix.toUpperCase(java.util.Locale.ROOT) + platform.length() + ":" + platform + value : prefix + value;
    }

    public boolean configured() {
        return kind.equals("name") || !platform.isEmpty();
    }

    /**
     * A named station whose platform Navigator does not know still shows its own departures; the entered
     * platform is then only the board's label. Station tags must match the tagged platform.
     */
    public boolean matchesPlatform(String actual) {
        if (!configured()) {
            return false;
        }
        if (platform.isEmpty() || actual == null || actual.isBlank()) {
            return kind.equals("name");
        }
        return platforms().contains(actual.strip());
    }

    /**
     * The platforms the board shows. Several are listed with ",", "、" or "・" ("1,2,3"), so one board can gather a
     * whole station's departures in departure order.
     */
    public java.util.List<String> platforms() {
        return java.util.Arrays.stream(platform.split("[,、，・]")).map(String::strip).filter(part -> !part.isEmpty()).toList();
    }

    public StationTarget withPlatform(String platform) {
        return new StationTarget(kind, value, platform);
    }

    /** Returns null for an absent or invalid key. Names retain their exact spelling and whitespace. */
    public static StationTarget parse(String key) {
        if (key == null || key.length() < 3 || key.length() > MAX_KEY) {
            return null;
        }
        try {
            return switch (key.substring(0, 2)) {
                case "n:" -> new StationTarget("name", key.substring(2));
                case "t:" -> new StationTarget("tag", key.substring(2));
                case "N:", "T:" -> {
                    int separator = key.indexOf(':', 2);
                    if (separator < 3 || separator > 4) {
                        yield null;
                    }
                    int length = Integer.parseInt(key.substring(2, separator));
                    int start = separator + 1;
                    if (length < 1 || length > MAX_PLATFORM || start + length >= key.length()) {
                        yield null;
                    }
                    var target = new StationTarget(key.charAt(0) == 'N' ? "name" : "tag", key.substring(start + length),
                        key.substring(start, start + length));
                    yield target.key().equals(key) ? target : null;
                }
                default -> null;
            };
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** Legacy targets without a platform can still be edited. */
    public static StationTarget read(String json) {
        try {
            var data = JsonParser.parseString(json);
            if (!data.isJsonObject()) {
                return null;
            }
            var value = data.getAsJsonObject().get("station");
            if (value == null || !value.isJsonObject()) {
                return null;
            }
            var station = value.getAsJsonObject();
            var kind = station.get("kind");
            var target = station.get("value");
            var platform = station.get("platform");
            if (kind == null || target == null || !kind.isJsonPrimitive() || !target.isJsonPrimitive()
                    || !kind.getAsJsonPrimitive().isString() || !target.getAsJsonPrimitive().isString()) return null;
            if (platform != null && (!platform.isJsonPrimitive() || !platform.getAsJsonPrimitive().isString())) {
                return null;
            }
            return new StationTarget(kind.getAsString(), target.getAsString(), platform == null ? "" : platform.getAsString());
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
