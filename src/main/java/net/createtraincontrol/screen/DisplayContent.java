package net.createtraincontrol.screen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public record DisplayContent(String screen, String data) {
    public static final int MAX_ID = 128;
    public static final int MAX_DATA = 16_384;
    private static final Map<String, Consumer<JsonObject>> SANITIZERS = new ConcurrentHashMap<>();

    public DisplayContent {
        ResourceLocation id = ResourceLocation.tryParse(screen);
        if (id == null || id.toString().length() > MAX_ID || id.getPath().startsWith("/") || id.getPath().contains("..")) {
            throw new IllegalArgumentException("Use a screen ID such as create_train_controlling_systems:welcome");
        }
        screen = id.toString();
        if (data.getBytes(StandardCharsets.UTF_8).length > MAX_DATA) {
            throw new IllegalArgumentException("Display data must be at most 16 KiB");
        }
        try {
            JsonElement json = JsonParser.parseString(data);
            if (!json.isJsonObject()) throw new IllegalArgumentException("Display data must be a JSON object");
            validateDepth(json, 0);
            var sanitizer = SANITIZERS.get(screen);
            if (sanitizer != null) {
                sanitizer.accept(json.getAsJsonObject());
            }
            data = json.toString();
        } catch (com.google.gson.JsonParseException exception) {
            throw new IllegalArgumentException("Display data must be valid JSON", exception);
        }
    }

    /** Lets an add-on drop data a screen must not take from its settings. Call during mod construction. */
    public static void sanitize(String screen, Consumer<JsonObject> sanitizer) {
        SANITIZERS.merge(screen, sanitizer, Consumer::andThen);
    }

    private static void validateDepth(JsonElement value, int depth) {
        if (depth > 32) throw new IllegalArgumentException("Display data is nested too deeply");
        if (value.isJsonObject()) {
            value.getAsJsonObject().entrySet().forEach(entry -> validateDepth(entry.getValue(), depth + 1));
        } else if (value.isJsonArray()) {
            value.getAsJsonArray().forEach(element -> validateDepth(element, depth + 1));
        }
    }

    public ResourceLocation resource() {
        ResourceLocation id = ResourceLocation.parse(screen);
        return id.withPath("screens/" + id.getPath() + ".html");
    }
}
