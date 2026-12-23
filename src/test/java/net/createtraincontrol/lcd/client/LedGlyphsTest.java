package net.createtraincontrol.lcd.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import net.createtraincontrol.screen.DisplayContent;
import net.createtraincontrol.screen.client.ScreenContext;
import org.junit.jupiter.api.Test;

class LedGlyphsTest {
    @Test
    void asciiUsesDoublePixelsAndOnePixelTracking() {
        var glyph = LedGlyphs.path(new byte[]{(byte) 0xf8, (byte) 0x88}, 8, 2);
        assertEquals(12, glyph.get(0).getAsInt());
        assertEquals("M0 0h10v2h-10zM0 2h2v2h-2zM8 2h2v2h-2z", glyph.get(1).getAsString());
    }

    @Test
    void unicodeJoinsRunsAcrossTheTwoBytesOfARow() {
        var glyph = LedGlyphs.path(new byte[]{3, (byte) 0xc0, 0, 1}, 16, 1);
        assertEquals(16, glyph.get(0).getAsInt());
        assertEquals("M6 0h4v1h-4zM15 1h1v1h-1z", glyph.get(1).getAsString());
    }

    @Test
    void leavesLcdAndPrintedHeadersUntouched() {
        var source = new ScreenContext("test", "null", "{}");
        var lcd = new DisplayContent("create_train_controlling_systems:jre_lcd_departures", "{}");
        var header = new DisplayContent("create_train_controlling_systems:jrw_led_departures", "{\"part\":\"sign\"}");
        assertSame(source, LedGlyphs.context(lcd, source));
        assertSame(source, LedGlyphs.context(header, source));
    }
}
