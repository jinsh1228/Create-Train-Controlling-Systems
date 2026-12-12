package net.createtraincontrol.lcd;

import net.minecraft.nbt.CompoundTag;
import net.createtraincontrol.lcd.train.StationNames;
import net.createtraincontrol.lcd.train.StationNames.Spellings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StationNamesTest {
    @Test
    void trimsSpellingsAndRejectsOnesThatCannotBeShown() {
        assertEquals(new Spellings("東京", "とうきょう", "Tōkyō"), Spellings.clean(" 東京 ", "とうきょう　", "Tōkyō"));
        assertEquals(Spellings.NONE, Spellings.clean(" ", "", ""));
        assertNotNull(Spellings.clean("駅".repeat(StationNames.MAX_LENGTH), "", ""));
        assertNull(Spellings.clean("駅".repeat(StationNames.MAX_LENGTH + 1), "", ""));
        assertNull(Spellings.clean("", "とう\nきょう", ""));
        var json = new Spellings("東京", "", "Tokyo").json();
        assertEquals("東京", json.get("kanji").getAsString());
        assertTrue(json.get("kana").isJsonNull());
    }

    @Test
    void keepsSpellingsByStationNameAcrossSaves() {
        var names = new StationNames();
        names.set("Central", new Spellings("中央", "ちゅうおう", "Central"));
        names.set("Harbour", new Spellings("", "みなと", ""));
        names.set("Harbour", Spellings.NONE);
        var loaded = StationNames.load(names.save(new CompoundTag(), null), null);
        assertEquals(new Spellings("中央", "ちゅうおう", "Central"), loaded.of("Central"));
        assertTrue(loaded.of("Harbour").isEmpty());
        assertTrue(loaded.of(null).isEmpty());
    }

    @Test
    void anUntouchedScreenFillsARenamedStationButNeverReplacesWhatTheNameHas() {
        var names = new StationNames();
        var shown = new Spellings("中央", "ちゅうおう", "Central");
        // Renamed to a name without spellings: the screen's spellings follow the station.
        names.accept("Central Station", shown, false);
        assertEquals(shown, names.of("Central Station"));
        // Renamed to a name another platform already spelled out: that platform's spellings stay.
        names.accept("Central Station", new Spellings("仮", "", ""), false);
        assertEquals(shown, names.of("Central Station"));
        // Typed by the player: replaced, and blanking all three removes the entry.
        names.accept("Central Station", new Spellings("中央駅", "", ""), true);
        assertEquals("中央駅", names.of("Central Station").kanji());
        names.accept("Central Station", Spellings.NONE, true);
        assertTrue(names.of("Central Station").isEmpty());
    }
}
