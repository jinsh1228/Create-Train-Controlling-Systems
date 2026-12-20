package net.createtraincontrol.lcd;

import net.createfrontier.screen.ClockSnapshot;

import static org.junit.jupiter.api.Assertions.*;

import net.createfrontier.screen.client.LcdFonts;
import net.createfrontier.screen.client.NativeRenderer;
import net.createfrontier.screen.client.ScreenCache.Viewport;
import net.createfrontier.screen.ScreenDocument;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

class BundledScreensTest {
    private final Path cache = Path.of("build", "test-native").toAbsolutePath();




    @Test
    void stationSignReversesItsDottedStripe() throws IOException {
        String html;
        try (var resource = getClass().getResourceAsStream(
                "/assets/create_train_controlling_systems/screens/nankai_station_sign.html")) {
            assertNotNull(resource);
            html = LcdFonts.withBundledFont(new ScreenDocument(resource.readAllBytes()));
        }
        try (var renderer = new NativeRenderer(cache)) {
            String custom = "{\"here\":\"中央\",\"color\":\"#e13165\"}";
            byte[] sign = renderer.render(NativeRenderer.hash(html + custom), html, custom, "null", "null", 640, 256, 1);
            int stripe = (143 * 640 + 320) * 4;
            assertArrayEquals(new byte[]{(byte) 0xe1, 0x31, 0x65, -1}, java.util.Arrays.copyOfRange(sign, stripe, stripe + 4));
            assertTrue(Byte.toUnsignedInt(sign[(248 * 640 + 320) * 4]) < 128, "No white logo strip");
            for (boolean reverse : new boolean[]{false, true}) {
                String data = "{\"here\":\"御幸辻\",\"reverse\":" + reverse + "}";
                byte[] pixels = renderer.render(NativeRenderer.hash(html + data), html, data, "null", "null", 640, 256, 1);
                int difference = 0;
                for (int y = 137; y < 150; y++) {
                    for (int x = 0; x < 60; x++) {
                        int left = (y * 640 + x) * 4;
                        int right = (y * 640 + 639 - x) * 4;
                        difference += Byte.toUnsignedInt(pixels[right + 1]) - Byte.toUnsignedInt(pixels[left + 1]);
                    }
                }
                assertTrue(reverse ? difference < -30000 : difference > 30000, "Green difference: " + difference);
            }
        }
    }

    @Test
    void rendersBundledDeparturesAtStandardAndWideSizesAndUpdatesStatus() throws IOException, InterruptedException {
        String html;
        try (var resource =
                getClass()
                        .getResourceAsStream(
                                "/assets/create_train_controlling_systems/screens/departures.html")) {
            assertNotNull(resource);
            html = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        String clock = new ClockSnapshot("createrailwaysnavigator", 8, 0, 0, 0L, null).json();
        String data = "{\"station\":{\"kind\":\"name\",\"value\":\"Central\",\"platform\":\"2\"}}";
        String board =
                "{\"target\":{\"key\":\"n:Central\",\"label\":\"Central\"},\"status\":\"ok\",\"now\":0,\"entries\":[{\"trainId\":\"one\",\"name\":\"Express"
                    + " 1\",\"destination\":\"Harbour\",\"service\":\"Rapid\",\"platform\":\"2\","
                    + "\"scheduledTime\":\"08:00\",\"departureTime\":\"08:02\",\"departureTick\":100,\"cancelled\":false,\"delayed\":true}]}";
        try (var renderer = new NativeRenderer(cache)) {
            for (int width : new int[]{512, 1024}) {
                String key = NativeRenderer.hash(html + width);
                byte[] initial =
                        renderer.render(key, html, data, "null", clock, board, width, 256, 1);
                assertEquals(NativeRenderer.frameBytes(width, 256, 1), initial.length);
                String cancelled = board.replace("\"cancelled\":false", "\"cancelled\":true");
                byte[] update =
                        renderer.render(key, html, data, "null", clock, cancelled, width, 256, 1);
                if (update.length == 0) {
                    Thread.sleep(100);
                    update =
                            renderer.render(
                                    key, html, data, "null", clock, cancelled, width, 256, 1);
                }
                assertEquals(initial.length, update.length);
                assertFalse(java.util.Arrays.equals(initial, update));
            }
        }
    }









    @Test
    void rendersTheBundledPreactScreenAndUpdatesItWithRealProtocolData() throws IOException, InterruptedException {
        String html;
        try (var resource =
                getClass()
                        .getResourceAsStream(
                                "/assets/create_train_controlling_systems/screens/welcome.html")) {
            assertNotNull(resource);
            html = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (var renderer = new NativeRenderer(cache)) {
            String key = NativeRenderer.hash(html);
            String train =
                    "{\"id\":\"test\",\"name\":\"Train"
                        + " Test\",\"status\":\"travelling\",\"speedKmh\":25,"
                        + "\"nextStation\":{\"name\":\"Foundry\"},\"distanceMeters\":420,\"arrivalSeconds\":60}";
            byte[] initial = renderer.render(key, html, "{}", train);
            assertArrayEquals(new byte[]{(byte) 219, (byte) 173, 88, -1}, java.util.Arrays.copyOf(initial, 4));
            String changed = train.replace("Foundry", "Central").replace("420", "100");
            byte[] update = renderer.render(key, html, "{}", changed);
            if (update.length == 0) {
                Thread.sleep(100);
                update = renderer.render(key, html, "{}", changed);
            }
            assertEquals(initial.length, update.length);
            assertFalse(java.util.Arrays.equals(initial, update));
        }
    }

    @Test
    void rendersBundledImagesAndAnimationThroughThePackagedProcess() throws IOException, InterruptedException {
        String html;
        try (var resource =
                getClass()
                        .getResourceAsStream(
                                "/assets/create_train_controlling_systems/screens/images.html")) {
            assertNotNull(resource);
            html = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (var renderer = new NativeRenderer(cache)) {
            String key = NativeRenderer.hash(html);
            byte[] initial = renderer.render(key, html, "{}");
            assertEquals(NativeRenderer.frameBytes(NativeRenderer.MAX_SCALE), initial.length);
            assertArrayEquals(new byte[]{16, 43, 40, -1}, java.util.Arrays.copyOf(initial, 4));
            Thread.sleep(220);
            byte[] animated = renderer.render(key, html, "{}");
            assertEquals(initial.length, animated.length);
            assertFalse(java.util.Arrays.equals(initial, animated));
        }
    }

    @Test
    void anchorsTheWelcomeFooterToTheScreenBottom() throws IOException {
        String html;
        try (var resource =
                getClass()
                        .getResourceAsStream(
                                "/assets/create_train_controlling_systems/screens/welcome.html")) {
            assertNotNull(resource);
            html = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (var renderer = new NativeRenderer(cache)) {
            for (String train :
                    new String[] {
                        // Without a train the welcome screen shows only the CTCS logo, so it has no footer to anchor.
                        "{\"status\":\"travelling\",\"speedKmh\":25,\"nextStation\":{\"name\":\"Foundry\"},\"distanceMeters\":420,\"arrivalSeconds\":62}",
                        "{\"status\":\"at_station\",\"speedKmh\":0,\"currentStation\":{\"name\":\"Central\",\"doors\":{\"side\":\"left\"}},\"departureSeconds\":15}"
                    }) {
                byte[] pixels =
                        renderer.render(NativeRenderer.hash(html + train), html, "{}", train);
                assertEquals(NativeRenderer.frameBytes(NativeRenderer.MAX_SCALE), pixels.length);
                int scale = NativeRenderer.MAX_SCALE;
                for (int y = 44 * scale; y < NativeRenderer.HEIGHT * scale; y++) {
                    int offset = (y * NativeRenderer.WIDTH * scale + 2 * scale) * 4;
                    byte[] expected = y < 222 * scale ? new byte[]{16, 27, 30, -1} : new byte[]{30, 51, 53, -1};
                    assertArrayEquals(
                            expected,
                            java.util.Arrays.copyOfRange(pixels, offset, offset + 4),
                            "Row " + y + ": " + train);
                }
            }
        }
    }

    @Test
    void bundledScreensFillWideAndTallPanels() throws IOException {
        var pages = new java.util.HashMap<String, String>();
        for (String screen : new String[] {"welcome", "telemetry", "images", "keihin_tohoku", "west_vision", "departures", "clock"}) {
            try (var resource = getClass().getResourceAsStream("/assets/create_train_controlling_systems/screens/" + screen + ".html")) {
                assertNotNull(resource, screen);
                pages.put(screen, LcdFonts.withBundledFont(new ScreenDocument(resource.readAllBytes())));
            }
            // Train screens fill any panel shape. (CFS's accelerator management app keeps the fixed viewport; CFS tests it.)
            assertTrue(net.createfrontier.screen.client.ScreenCache.flexible(pages.get(screen)), screen);
        }
        try (var renderer = new NativeRenderer(cache)) {
            String welcome = pages.get("welcome");
            // A linked train: the header and footer layout (the idle logo screen has neither).
            String moving = "{\"status\":\"travelling\",\"speedKmh\":25,\"nextStation\":{\"name\":\"Foundry\"},\"distanceMeters\":420,\"arrivalSeconds\":62}";
            byte[] wide = renderer.render(NativeRenderer.hash(welcome + "wide"), welcome, "{}", moving, "null", 1024, 256, 1);
            // The header reaches the right edge and the footer the lower right corner.
            assertArrayEquals(new byte[]{(byte) 219, (byte) 173, 88, -1}, java.util.Arrays.copyOfRange(wide, 1023 * 4, 1024 * 4));
            assertArrayEquals(new byte[]{30, 51, 53, -1}, java.util.Arrays.copyOfRange(wide, wide.length - 4, wide.length));
            byte[] tall = renderer.render(NativeRenderer.hash(welcome + "tall"), welcome, "{}", moving, "null", 512, 512, 1);
            assertEquals(NativeRenderer.frameBytes(512, 512, 1), tall.length);
            assertArrayEquals(new byte[]{(byte) 219, (byte) 173, 88, -1}, java.util.Arrays.copyOfRange(tall, 511 * 4, 512 * 4));
            // The footer stays at the bottom of the taller panel, with the body colour where it was on a 256 high one.
            int row = 512 * 4;
            assertArrayEquals(new byte[]{16, 27, 30, -1}, java.util.Arrays.copyOfRange(tall, 240 * row + 8, 240 * row + 12));
            assertArrayEquals(new byte[]{30, 51, 53, -1}, java.util.Arrays.copyOfRange(tall, 511 * row + 8, 511 * row + 12));
            // Without a train the Keihin-Tohoku line runs off the display: its pointed end is at the right edge of a wider one.
            String keihin = pages.get("keihin_tohoku");
            byte[] route = renderer.render(NativeRenderer.hash(keihin + "wide"), keihin, "{}", "null", "null", 1024, 256, 1);
            int end = (217 * 1024 + 1010) * 4;
            assertArrayEquals(new byte[]{0, (byte) 200, -1, -1}, java.util.Arrays.copyOfRange(route, end, end + 4));
        }
    }


    @Test
    void updatesDoorSideAnnouncementsFromStationData() throws IOException, InterruptedException {
        String html;
        try (var resource =
                getClass()
                        .getResourceAsStream(
                                "/assets/create_train_controlling_systems/screens/welcome.html")) {
            assertNotNull(resource);
            html = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (var renderer = new NativeRenderer(cache)) {
            String key = NativeRenderer.hash(html);
            String train =
                    "{\"status\":\"travelling\",\"name\":\"Door Test\",\"speedKmh\":25,"
                        + "\"nextStation\":{\"name\":\"Central\",\"doors\":{\"mode\":\"north\",\"side\":\"left\",\"source\":\"live\"}}}";
            byte[] left = renderer.render(key, html, "{}", train);
            String changed = train.replace("left", "right").replace("north", "south");
            byte[] right = renderer.render(key, html, "{}", changed);
            if (right.length == 0) {
                Thread.sleep(100);
                right = renderer.render(key, html, "{}", changed);
            }
            assertEquals(left.length, right.length);
            assertFalse(java.util.Arrays.equals(left, right));
        }
    }
}
