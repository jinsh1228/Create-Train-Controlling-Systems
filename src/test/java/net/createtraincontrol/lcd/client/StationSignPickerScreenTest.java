package net.createtraincontrol.lcd.client;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class StationSignPickerScreenTest {
    private BoardSignPresets.Preset preset(String number) {
        var board = JsonParser.parseString("""
                {"line":{"name":"高野線","letter":"NK"},
                 "stations":[{"name":"御幸辻","number":"%s","en":"Miyukitsuji"}]}
                """.formatted(number)).getAsJsonObject();
        return new BoardSignPresets.Preset(number, board);
    }

    @Test
    void onlyFillMissingUnambiguousValues() {
        var data = JsonParser.parseString("""
                {"lineName":"高野線","here":"御幸辻","hereEn":"Existing"}
                """).getAsJsonObject();
        var conflict = data.deepCopy();
        StationSignPickerScreen.supplement(data, List.of(preset("76")));
        assertFalse(data.has("lineName"));
        assertEquals("Existing", data.get("hereEn").getAsString());
        assertEquals("NK 76", data.get("hereNumber").getAsString());
        StationSignPickerScreen.supplement(conflict, List.of(preset("76"), preset("77")));
        assertFalse(conflict.has("hereNumber"));
    }
}
