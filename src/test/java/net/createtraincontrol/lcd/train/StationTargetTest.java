package net.createtraincontrol.lcd.train;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StationTargetTest {
    @Test
    void keepsLiteralNamesAndCanonicalTagIdentitiesSeparate() {
        var name = new StationTarget("name", " Central: 1 ");
        assertEquals("n: Central: 1 ", name.key());
        assertEquals(name, StationTarget.parse(name.key()));
        assertEquals(name, StationTarget.read("{\"station\":{\"kind\":\"name\",\"value\":\" Central: 1 \"},\"destination\":\"Harbour\"}"));
        String id = UUID.randomUUID().toString();
        var tag = new StationTarget("tag", id.toUpperCase(java.util.Locale.ROOT));
        assertEquals("t:" + id, tag.key());
        assertEquals(tag, StationTarget.parse(tag.key()));
        assertEquals(tag, StationTarget.read("{\"station\":{\"kind\":\"tag\",\"value\":\"" + id + "\"}}"));
        assertNotEquals(new StationTarget("name", id).key(), tag.key());
    }

    @Test
    void rejectsInvalidSettingsWithoutTurningThemIntoStationNames() {
        assertNull(StationTarget.read(null));
        for (String data : new String[]{"", "{", "null", "[]", "{}", "{\"station\":null}",
                "{\"station\":{\"kind\":\"name\",\"value\":4}}", "{\"station\":{\"kind\":\"tag\",\"value\":\"Central\"}}"}) {
            assertNull(StationTarget.read(data), data);
        }
        for (String key : new String[]{"", "n:", "n: ", "t:not-a-uuid", "x:Central", "n:" + "a".repeat(257)}) {
            assertNull(StationTarget.parse(key), key);
        }
        assertThrows(IllegalArgumentException.class, () -> new StationTarget("name", " "));
        assertThrows(IllegalArgumentException.class, () -> new StationTarget("station", "Central"));
        assertEquals(256, StationTarget.parse("n:" + "a".repeat(256)).value().length());
    }
}
