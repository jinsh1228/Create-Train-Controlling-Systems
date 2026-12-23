package net.createtraincontrol.lcd.client;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.createtraincontrol.lcd.ScreenSettings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Departure-board signage saved on this computer, in the game folder's create_train_controlling_systems/lcd/board-signage.json
 * (copied once from create_frontier_science/lcd/ when it was saved by CFS).
 * Each preset keeps only the signage of a JR East style board (line, direction, station and train-type names), never the
 * station the board is bound to. Loading a preset fills the signage screen; nothing changes until the designer is done.
 */
public final class BoardSignPresets {
    public static final int MAX_NAME = 48;
    public static final int MAX_PRESETS = 32;
    private static final long MAX_BYTES = 1024 * 1024;
    private static final Gson GSON = new Gson();
    private final Path file;

    public record Preset(String name, JsonObject signage) {
        public Preset {
            if (name == null || name.isBlank() || name.length() > MAX_NAME || name.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Invalid preset name");
            }
            if (signage == null) throw new IllegalArgumentException("Missing signage");
            var copy = new JsonObject();
            for (var key : ScreenSettings.SIGNAGE) {
                if (signage.has(key)) copy.add(key, signage.get(key).deepCopy());
            }
            signage = copy;
        }
    }

    public BoardSignPresets(Path gameDirectory) {
        file = LcdPresets.legacyCopy(gameDirectory, "lcd/board-signage.json");
    }

    public Path file() {
        return file;
    }

    /** Saved presets in their saved order. Entries that are not valid signage are left out. */
    public List<Preset> list() throws IOException {
        if (Files.notExists(file)) return List.of();
        if (Files.size(file) > MAX_BYTES) throw new IOException("Signage preset file is too large");
        var presets = new ArrayList<Preset>();
        try {
            for (var element : JsonParser.parseString(Files.readString(file)).getAsJsonArray()) {
                var object = element.getAsJsonObject();
                try {
                    var preset = new Preset(object.get("name").getAsString(), object.getAsJsonObject("signage"));
                    if (valid(preset.signage())) presets.add(preset);
                } catch (RuntimeException ignored) {
                    // A damaged entry does not hide the others.
                }
            }
        } catch (RuntimeException exception) {
            throw new IOException("Invalid signage preset file", exception);
        }
        return presets;
    }

    /** Saves or replaces the preset of that name. */
    public void save(Preset preset) throws IOException {
        if (!valid(preset.signage())) throw new IOException("Invalid signage");
        var presets = new ArrayList<>(list());
        presets.removeIf(existing -> existing.name().equals(preset.name()));
        if (presets.size() >= MAX_PRESETS) throw new IOException("Too many signage presets");
        presets.add(preset);
        write(presets);
    }

    public void delete(String name) throws IOException {
        var presets = new ArrayList<>(list());
        if (presets.removeIf(preset -> preset.name().equals(name))) write(presets);
    }

    /** Signage an ordinary player could write on a board: the same check the server makes. An empty preset is allowed. */
    static boolean valid(JsonObject signage) {
        try {
            return signage.isEmpty() || ScreenSettings.valid(new net.createtraincontrol.screen.DisplayContent(
                    "create_train_controlling_systems:jre_lcd_departures", signage.toString()));
        } catch (IllegalArgumentException tooLarge) {
            return false;
        }
    }

    private void write(List<Preset> presets) throws IOException {
        var array = new JsonArray();
        for (var preset : presets) {
            var object = new JsonObject();
            object.addProperty("name", preset.name());
            object.add("signage", preset.signage());
            array.add(object);
        }
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "board-signage-", ".json");
        try {
            Files.writeString(temporary, GSON.toJson(array));
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
