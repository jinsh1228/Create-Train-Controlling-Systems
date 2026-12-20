package net.createtraincontrol.train.dispatch;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import java.util.Collections;
import java.util.List;
import net.createtraincontrol.lcd.network.SignCatalog;
import net.createtraincontrol.lcd.train.StationNames.Spellings;
import org.junit.jupiter.api.Test;

class SignRoutesTest {
    @Test
    void filteredResultsKeepOriginalNeighboursAndLineColour() {
        var first = SignRoutes.stop("橋本 (NK77)", "", new Spellings("", "", ""));
        var here = SignRoutes.stop("[NK76]御幸辻", "", new Spellings("御幸辻", "みゆきつじ", "Miyukitsuji"));
        var last = SignRoutes.stop("林間田園都市 1番線", "林間田園都市", new Spellings("", "", ""));
        var stops = List.of(first, here, last);
        var choices = SignRoutes.choices("高野線", 0xff0652ad, stops, false, "miyuki", 0);
        assertEquals(1, choices.size());
        var data = JsonParser.parseString(choices.getFirst().data()).getAsJsonObject();
        assertEquals("#0652ad", data.get("color").getAsString());
        assertEquals("橋本", data.get("left").getAsString());
        assertEquals("NK 77", data.get("leftNumber").getAsString());
        assertEquals("NK 76", data.get("hereNumber").getAsString());
        assertEquals("みゆきつじ", data.get("kana").getAsString());
        assertEquals("林間田園都市", data.get("right").getAsString());
        assertFalse(data.has("rightNumber"));
        var reply = new SignCatalog.Reply(42, choices, true);
        var buffer = Unpooled.buffer();
        try {
            SignCatalog.Reply.CODEC.encode(buffer, reply);
            assertEquals(reply, SignCatalog.Reply.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void onlyLoopsWrapAndPaginationIsBounded() {
        var a = new SignRoutes.Stop("A", "", "", "");
        var b = new SignRoutes.Stop("B", "", "", "");
        var c = new SignRoutes.Stop("C", "", "", "");
        var stops = List.of(a, b, c);
        var open = SignRoutes.choices("line", 0, stops, false, "", 0);
        assertFalse(JsonParser.parseString(open.getFirst().data()).getAsJsonObject().has("left"));
        assertFalse(JsonParser.parseString(open.getLast().data()).getAsJsonObject().has("right"));
        var loop = SignRoutes.choices("line", 0, stops, true, "", 0);
        assertEquals("C", JsonParser.parseString(loop.getFirst().data()).getAsJsonObject().get("left").getAsString());
        var turnback = SignRoutes.choices("line", 0, List.of(a, b, a), false, "b", 0);
        assertFalse(JsonParser.parseString(turnback.getFirst().data()).getAsJsonObject().has("right"));
        var page = SignRoutes.choices("line", 0, Collections.nCopies(70, a), false, "", 32);
        assertEquals(33, page.size());
        assertEquals("32", page.getFirst().key());
    }
}
