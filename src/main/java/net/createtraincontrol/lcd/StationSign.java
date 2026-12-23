package net.createtraincontrol.lcd;

import com.google.gson.JsonObject;
import java.util.List;
import net.createtraincontrol.screen.DisplayContent;

/** Station sign designs share a draft so changing the artwork keeps all three stations. */
public final class StationSign {
    public static final String NANKAI = "create_train_controlling_systems:nankai_station_sign";
    public static final List<String> FIELDS = List.of("left", "here", "right", "leftEn", "hereEn", "rightEn",
            "leftNumber", "hereNumber", "rightNumber", "kana");
    public static final String EXAMPLE = """
            {"left":"橋本","here":"御幸辻","right":"林間田園都市","kana":"みゆきつじ",
             "leftEn":"Hashimoto","hereEn":"Miyukitsuji","rightEn":"Rinkanden’entoshi",
             "leftNumber":"NK 77","hereNumber":"NK 76","rightNumber":"NK 75"}""";
    public static final DisplayPanel PANEL = new DisplayPanel(new DisplayContent(NANKAI, EXAMPLE),
            8, 8, 40, 16, 0, 0, 0, 0, 0, true);

    private StationSign() {}

    public static boolean supports(String id) {
        var entry = ScreenCatalog.find(id);
        return entry != null && entry.group().equals("station_sign");
    }

    public static DisplayContent select(DisplayContent previous, String id) {
        boolean fromSign = supports(previous.screen());
        boolean toSign = supports(id);
        String data = previous.data();
        if (toSign && !fromSign) {
            data = EXAMPLE;
        } else if (fromSign && !toSign) {
            data = "{}";
        }
        return new DisplayContent(id, data);
    }

    public static int limit(String key) {
        return key.endsWith("Number") ? 12 : ScreenSettings.MAX_SIGN;
    }

    static boolean valid(JsonObject data) {
        for (var entry : data.entrySet()) {
            String key = entry.getKey();
            var value = entry.getValue();
            if (key.equals("reverse")) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
                    return false;
                }
            } else if (key.equals("color")) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                        || !value.getAsString().matches("#[0-9a-fA-F]{6}")) {
                    return false;
                }
            } else if (!FIELDS.contains(key) || !ScreenSettings.sign(value, limit(key))) {
                return false;
            }
        }
        return data.has("here");
    }
}
