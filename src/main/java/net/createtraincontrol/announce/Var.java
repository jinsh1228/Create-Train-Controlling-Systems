package net.createtraincontrol.announce;

import java.util.Locale;

/** What a broadcast can say about the train and the platform: the variables of a text and the words of the dictionary. */
public enum Var {
    PLATFORM("platform", "番線"),
    CATEGORY("category", "種別"),
    DESTINATION("destination", "行き先"),
    LINE("line", "路線"),
    STATION("station", "駅"),
    /** Which side the doors open at the station: 右側, 左側 or 両側 (from the station's door setting and the way trains stop there). */
    DOORS("doors", "ドア"),
    /** The train's stop after the station {@link #STATION} names (its schedule's next station there). */
    NEXT_STOP("next_stop", "次の停車駅"),
    /** The stops between the station and the destination, "A、B、C" (empty when the next stop is the destination). */
    STOPS("stops", "途中の停車駅");

    public final String key;
    public final String japanese;

    Var(String key, String japanese) {
        this.key = key;
        this.japanese = japanese;
    }

    public static Var byKey(String key) {
        for (Var var : values()) {
            if (var.key.equalsIgnoreCase(key)) {
                return var;
            }
        }
        return PLATFORM;
    }

    public static Var byId(int id) {
        return values()[Math.max(0, Math.min(values().length - 1, id))];
    }

    /** The values of the variables for one train at one platform; an empty one is unknown. */
    /**
     * The values as spoken (a station's kana reading where one is set); {@code written} keeps the written name of a value
     * spoken otherwise, which recorded words are still found by.
     */
    public record Values(String platform, String category, String destination, String line, String station, String doors,
                         String nextStop, String stops, java.util.Map<Var, String> written) {
        public static final Values NONE = new Values("", "", "", "", "", "");

        public Values(String platform, String category, String destination, String line, String station, String doors) {
            this(platform, category, destination, line, station, doors, java.util.Map.of());
        }

        public Values(String platform, String category, String destination, String line, String station, String doors,
                      java.util.Map<Var, String> written) {
            this(platform, category, destination, line, station, doors, "", "", written);
        }

        /** The written form of the value: what a recorded word for it is saved under. */
        public String written(Var var) {
            return written.getOrDefault(var, get(var));
        }

        public String get(Var var) {
            return switch (var) {
                case PLATFORM -> platform;
                case CATEGORY -> category;
                case DESTINATION -> destination;
                case LINE -> line;
                case STATION -> station;
                case DOORS -> doors;
                case NEXT_STOP -> nextStop;
                case STOPS -> stops;
            };
        }

        public Values withPlatform(String label) {
            return new Values(label == null ? "" : label, category, destination, line, station, doors, nextStop, stops, written);
        }

        /** Whether {@code template} uses a variable that has no value. */
        public boolean lacks(String template) {
            for (Var var : Var.values()) {
                if (get(var).isEmpty() && (template.contains("{" + var.key + "}") || template.contains("{" + var.japanese + "}"))) {
                    return true;
                }
            }
            return false;
        }

        /** {@code template} with {@code {platform}} (or {@code {番線}}) and the other variables replaced by their values. */
        public String fill(String template) {
            String out = template;
            for (Var var : Var.values()) {
                out = out.replace("{" + var.key + "}", get(var)).replace("{" + var.japanese + "}", get(var));
            }
            return out;
        }
    }

    /** The key a dictionary word is found by: the spoken value without case or edge blanks. */
    public static String normalize(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }
}
