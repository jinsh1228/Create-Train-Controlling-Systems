package net.createtraincontrol.lcd;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import net.createtraincontrol.lcd.client.BoardSignPresets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class BoardSignPresetsTest {
    @TempDir
    Path game;

    @Test
    void savesOnlySignageAndReplacesByName() throws Exception {
        var presets = new BoardSignPresets(game);
        assertTrue(presets.list().isEmpty());
        var signage = JsonParser.parseString("{\"station\":{\"kind\":\"name\",\"value\":\"大宮\"},\"line\":{\"name\":\"高崎線\",\"color\":\"#f68b1e\"},"
                + "\"stations\":[{\"name\":\"熱海\",\"en\":\"Atami\"}],\"services\":[{\"name\":\"普通\",\"en\":\"Local\"}]}").getAsJsonObject();
        presets.save(new BoardSignPresets.Preset("大宮 高崎線", signage));
        var saved = presets.list();
        assertEquals(1, saved.size());
        assertFalse(saved.getFirst().signage().has("station"), "The bound station is not part of a preset");
        assertEquals("Atami", saved.getFirst().signage().getAsJsonArray("stations").get(0).getAsJsonObject().get("en").getAsString());
        presets.save(new BoardSignPresets.Preset("大宮 高崎線", JsonParser.parseString("{\"direction\":\"東京方面\"}").getAsJsonObject()));
        assertEquals(1, presets.list().size());
        assertEquals("東京方面", presets.list().getFirst().signage().get("direction").getAsString());
        assertTrue(Files.readString(presets.file()).contains("東京方面"));
        presets.delete("大宮 高崎線");
        assertTrue(presets.list().isEmpty());
    }

    @Test
    void refusesWhatTheServerWouldRefuseAndSkipsDamagedEntries() throws Exception {
        var presets = new BoardSignPresets(game);
        assertThrows(Exception.class, () -> presets.save(new BoardSignPresets.Preset("bad",
                JsonParser.parseString("{\"line\":{\"color\":\"orange\"}}").getAsJsonObject())));
        assertThrows(IllegalArgumentException.class, () -> new BoardSignPresets.Preset(" ", JsonParser.parseString("{}").getAsJsonObject()));
        for (int i = 0; i < BoardSignPresets.MAX_PRESETS; i++) {
            presets.save(new BoardSignPresets.Preset("p" + i, JsonParser.parseString("{}").getAsJsonObject()));
        }
        assertThrows(Exception.class, () -> presets.save(new BoardSignPresets.Preset("one more", JsonParser.parseString("{}").getAsJsonObject())));
        Files.writeString(presets.file(), "[{\"name\":\"ok\",\"signage\":{\"direction\":\"大船方面\",\"boarding\":\"○\"}},{\"name\":\"\"},"
                + "{\"name\":\"bad\",\"signage\":{\"direction\":\"a\\nb\"}}]");
        var loaded = presets.list();
        assertEquals(1, loaded.size());
        assertEquals("{\"direction\":\"大船方面\"}", loaded.getFirst().signage().toString());
        Files.writeString(presets.file(), "not json");
        assertThrows(java.io.IOException.class, presets::list);
    }
}
