package net.createtraincontrol.lcd;

import net.createtraincontrol.screen.DisplayContent;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ScreenSettingsTest {
    @Test
    void stationSignUsesPrintedPanelAndValidatesManualData() {
        String id = StationSign.NANKAI;
        assertTrue(StationSign.PANEL.printed());
        assertTrue(ScreenSettings.valid(StationSign.PANEL.content()));
        assertEquals(StationSign.PANEL.content(), StationSign.select(DisplayPanel.DEFAULT_CONTENT, id));
        var terminus = new DisplayContent(id, "{\"here\":\"港\",\"reverse\":true}");
        assertTrue(ScreenSettings.valid(terminus));
        assertTrue(valid(id, "{\"here\":\"港\",\"color\":\"#00fF48\"}"));
        assertFalse(valid(id, "{\"here\":\"港\",\"color\":\"#12345600\"}"));
        assertFalse(valid(id, "{\"here\":\"港\",\"color\":\"red\"}"));
        assertEquals(terminus, StationSign.select(terminus, id));
        assertEquals(DisplayPanel.DEFAULT_CONTENT, StationSign.select(terminus, DisplayPanel.DEFAULT_CONTENT.screen()));
        assertFalse(valid(id, "{}"));
        assertFalse(valid(id, "{\"here\":\" \"}"));
        assertFalse(valid(id, "{\"here\":\"港\\n駅\"}"));
        assertFalse(valid(id, "{\"here\":\"港\",\"hereNumber\":\"1234567890123\"}"));
        assertFalse(valid(id, "{\"here\":\"港\",\"reverse\":1}"));
        assertFalse(valid(id, "{\"here\":\"港\",\"unknown\":\"test\"}"));
    }

    @Test
    void allowsOnlyBoundedBundledDisplaySettingsForOrdinaryPlayers() {
        assertNull(ScreenCatalog.find("create_frontier_science:accelerator_control"));
        assertFalse(valid("create_frontier_science:accelerator_control", "{}"));
        assertFalse(valid("create_frontier_science:accelerator_control", "{\"machines\":[1]}"));
        assertTrue(
                valid(
                        "create_train_controlling_systems:departures",
                        "{\"station\":{\"kind\":\"name\",\"value\":\"中央駅\"}}"));
        assertFalse(
                valid(
                        "create_train_controlling_systems:keihin_tohoku",
                        "{\"destination\":\"港\",\"line\":{\"color\":\"#12ab34\",\"letter\":\"CR\"},\"stations\":[{\"name\":\"中央\",\"number\":1,\"en\":\"Central\"}]}"));
        assertTrue(valid("create_train_controlling_systems:west_vision", "{}"));
        String signage = "{\"station\":{\"kind\":\"name\",\"value\":\"大宮\"},\"line\":{\"name\":\"高崎線\",\"en\":\"Takasaki Line\",\"letter\":\"JU\"},"
                + "\"direction\":\"大宮・東京・新宿・横浜方面\",\"directionEn\":\"for Ōmiya, Tōkyō, Shinjuku & Yokohama\"}";
        for (String board : ScreenSettings.STATION_BOARDS) {
            assertTrue(valid(board, "{\"station\":{\"kind\":\"name\",\"value\":\"蒲田\"}}"));
            assertEquals(ScreenSettings.SIGNED_BOARDS.contains(board), valid(board, signage), board);
        }
        String led = "create_train_controlling_systems:jre_led_departures";
        assertTrue(valid(led, "{\"direction\":\"大船方面\"}"));
        assertTrue(valid(led, "{\"line\":{\"color\":\"#f68b1e\"}}"));
        assertTrue(valid(led, "{\"line\":{\"color\":\"#f68b1eff\"}}"));
        assertFalse(valid(led, "{\"line\":{\"color\":\"orange\"}}"));
        assertTrue(valid(led, "{\"stations\":[{\"name\":\"長居\",\"en\":\"Nagai\",\"number\":\"24\"},{\"name\":\"鶴ケ丘\"}],"
                + "\"services\":[{\"name\":\"快速\",\"en\":\"Rapid Service\"}]}"));
        assertFalse(valid(led, "{\"stations\":[{\"en\":\"Nagai\"}]}"));
        assertFalse(valid(led, "{\"stations\":[{\"name\":\"長居\",\"kana\":\"ながい\"}]}"));
        assertFalse(valid(led, "{\"stations\":[{\"name\":\"長居\",\"number\":\"123456789\"}]}"));
        assertFalse(valid(led, "{\"stations\":[{\"name\":\"長居\",\"number\":24}]}"));
        assertFalse(valid(led, "{\"stations\":[]}"));
        assertFalse(valid(led, "{\"services\":[{\"name\":\"快速\",\"number\":\"1\"}]}"));
        assertFalse(valid(led, "{\"stations\":[" + "{\"name\":\"a\"},".repeat(ScreenSettings.MAX_STATIONS) + "{\"name\":\"b\"}]}"));
        assertFalse(valid("create_train_controlling_systems:departures", "{\"stations\":[{\"name\":\"長居\"}]}"));
        String west = "create_train_controlling_systems:jrw_led_departures";
        assertTrue(valid(west, "{\"through\":[{\"letter\":\"P\",\"color\":\"#1d4fa0\"},{\"letter\":\"Q\"}]}"));
        assertFalse(valid(west, "{\"through\":[{\"color\":\"#1d4fa0\"}]}"));
        assertFalse(valid(west, "{\"through\":[{\"letter\":\"P\",\"color\":\"blue\"}]}"));
        assertFalse(valid(west, "{\"through\":[" + "{\"letter\":\"P\"},".repeat(ScreenSettings.MAX_THROUGH) + "{\"letter\":\"Q\"}]}"));
        assertFalse(valid("create_train_controlling_systems:departures", "{\"boarding\":\"△\"}"));
        // The platform number is signage; the JR East board with a platform number splits like the JR West board.
        String platformBoard = "create_train_controlling_systems:jre_led_platform_departures";
        assertTrue(valid(platformBoard, "{\"platform\":\"10\",\"part\":\"sign\",\"line\":{\"name\":\"東海道線\",\"letter\":\"JT\"}}"));
        assertTrue(valid(platformBoard, "{\"part\":\"led\",\"station\":{\"kind\":\"name\",\"value\":\"東京\"}}"));
        assertFalse(valid(platformBoard, "{\"platform\":\"123456789\"}"));
        assertFalse(valid(platformBoard, "{\"platform\":10}"));
        assertFalse(valid("create_train_controlling_systems:departures", "{\"platform\":\"10\"}"));
        assertFalse(valid(led, "{\"part\":\"sign\"}"));
        assertFalse(valid(led, "{\"line\":{\"letter\":\"JUJUJ\"}}"));
        assertFalse(valid(led, "{\"line\":{}}"));
        assertFalse(valid(led, "{\"direction\":\" \"}"));
        assertFalse(valid(led, "{\"direction\":\"" + "あ".repeat(ScreenSettings.MAX_SIGN + 1) + "\"}"));
        assertTrue(valid(led, "{\"direction\":\"" + "あ".repeat(ScreenSettings.MAX_SIGN) + "\"}"));
        assertFalse(valid(led, "{\"direction\":\"a\\nb\"}"));
        assertFalse(valid(led, "{\"direction\":1}"));
        assertFalse(valid(led, "{\"destination\":\"港\"}"));
        assertFalse(
                valid(
                        "create_train_controlling_systems:west_vision",
                        "{\"stations\":[{\"name\":\"大阪\",\"number\":47}]}"));
        assertFalse(valid("custom:screen", "{\"destination\":\"港\"}"));
        assertFalse(
                valid(
                        "create_train_controlling_systems:departures",
                        "{\"station\":{\"kind\":\"name\",\"value\":\"中央\",\"extra\":true}}"));
        assertFalse(valid("create_train_controlling_systems:welcome", "{\"html\":\"<script>1</script>\"}"));
        assertFalse(valid("create_train_controlling_systems:welcome", "{\"destination\":\"bad\\ntext\"}"));
        assertFalse(
                valid(
                        "create_train_controlling_systems:keihin_tohoku",
                        "{\"line\":{\"color\":\"url(file:///tmp/x)\"}}"));
        assertFalse(
                valid("create_train_controlling_systems:keihin_tohoku", "{\"stations\":[{\"name\":\"\"}]}"));
        assertFalse(
                valid(
                        "create_train_controlling_systems:keihin_tohoku",
                        "{\"stations\":[{\"name\":\"中央\",\"number\":1.2}]}"));
    }

    @Test
    void dropsLegacyBoardingMarksFromSavedSigns() {
        String saved = "{\"boarding\":\"○\",\"through\":[{\"letter\":\"P\"}]}";
        for (String board : ScreenSettings.SIGNED_BOARDS) {
            DisplayContent content = new DisplayContent(board, saved);
            assertEquals("{\"through\":[{\"letter\":\"P\"}]}", content.data());
            assertTrue(ScreenSettings.valid(content));
        }
        assertEquals(saved, new DisplayContent("custom:screen", saved).data());
    }

    private boolean valid(String screen, String json) {
        return ScreenSettings.valid(new DisplayContent(screen, json));
    }
}
