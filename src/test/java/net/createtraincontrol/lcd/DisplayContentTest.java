package net.createtraincontrol.lcd;

import net.createtraincontrol.screen.DisplayContent;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DisplayContentTest {
    @Test
    void acceptsResourceIdsAndNormalizesJson() {
        var content = new DisplayContent("railway:platform/one", "{ \"nextStation\": \"鋳造所\" }");
        assertEquals("railway:screens/platform/one.html", content.resource().toString());
        assertEquals("{\"nextStation\":\"鋳造所\"}", content.data());
    }

    @Test
    void rejectsPathsInvalidJsonAndExcessiveInput() {
        for (String id : new String[]{"file:///secret", "create_frontier_science:../secret", "create_frontier_science:/secret", "https://example.org/page"}) {
            assertThrows(IllegalArgumentException.class, () -> new DisplayContent(id, "{}"));
        }
        assertThrows(IllegalArgumentException.class, () -> new DisplayContent("a".repeat(DisplayContent.MAX_ID), "{}"));
        for (String json : new String[]{"[]", "null", "{", "{\"x\":\"" + "あ".repeat(6000) + "\"}", "{\"x\":" + "[".repeat(40) + "0" + "]".repeat(40) + "}"}) {
            assertThrows(IllegalArgumentException.class, () -> new DisplayContent("create_train_controlling_systems:welcome", json));
        }
    }

    @Test
    void rejectsNonFiniteDisplayGeometry() {
        assertThrows(IllegalArgumentException.class,
                () -> new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, Float.NaN, 8, 14, 7, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 8, 14, 7, 0, 0, 0, 17, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 8, 14, 7, 0, 0, 0, 0, Float.NaN));
    }
}
