package net.createtraincontrol.lcd.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipInputStream;
import net.createtraincontrol.screen.DisplayContent;
import net.createtraincontrol.screen.client.ScreenContext;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/** Client-only bridge from Minecraft bitmap fonts to the LED screens' SVG paths. */
public final class LedGlyphs {
    private static final Set<String> BOARDS = Set.of(
            "create_train_controlling_systems:jre_led_departures",
            "create_train_controlling_systems:jre_led_platform_departures",
            "create_train_controlling_systems:jrw_led_departures");
    // Text composed by the screens themselves, in addition to the received names and notices.
    private static final String LABELS = "0123456789: -+./—…　：・駅名か、タグと番線を設定してください"
            + "運行情報読み込中です発車予はありませんが見つ利用き取得休電停もな当方面約分両遅";
    private record Key(DisplayContent content, String station) {}
    private static final LinkedHashMap<Key, String> CACHE = new LinkedHashMap<>();
    private static LedGlyphs font;
    private final Map<Integer, byte[]> unicode = new HashMap<>();
    private final Map<Integer, JsonArray> bitmap = new HashMap<>();

    private LedGlyphs(ResourceManager resources) {
        try {
            loadHex(resources, "unifont");
            if (Minecraft.getInstance().options.japaneseGlyphVariants().get()) {
                loadHex(resources, "unifont_jp");
            }
            loadAscii(resources);
        } catch (IOException | RuntimeException failure) {
            LogUtils.getLogger().warn("Cannot load all LED glyphs, falling back to the board font", failure);
        }
    }

    public static void clear() {
        CACHE.clear();
        font = null;
    }

    public static ScreenContext context(DisplayContent content, ScreenContext source) {
        if (!BOARDS.contains(content.screen())) {
            return source;
        }
        var key = new Key(content, source.station());
        String station = CACHE.get(key);
        if (station == null) {
            var data = JsonParser.parseString(content.data()).getAsJsonObject();
            var part = data.get("part");
            if (part != null && part.isJsonPrimitive() && "sign".equals(part.getAsString())) {
                remember(key, source.station());
                return source;
            }
            if (font == null) {
                font = new LedGlyphs(Minecraft.getInstance().getResourceManager());
            }
            var json = JsonParser.parseString(source.station());
            var state = json.isJsonObject() ? json.getAsJsonObject() : new JsonObject();
            if (!json.isJsonObject()) {
                state.addProperty("ledOnly", true);
            }
            var glyphs = new JsonObject();
            (LABELS + source.station() + content.data()).codePoints().distinct().limit(512).forEach(cp -> {
                var glyph = font.lookup(cp);
                if (glyph != null) {
                    glyphs.add(Character.toString(cp), glyph);
                }
            });
            state.add("ledGlyphs", glyphs);
            station = state.toString();
            remember(key, station);
        }
        return new ScreenContext(source.scope(), source.json(), station, source.facility());
    }

    private static void remember(Key key, String station) {
        if (CACHE.size() >= 32) {
            CACHE.pollFirstEntry();
        }
        CACHE.put(key, station);
    }

    private void loadHex(ResourceManager resources, String name) throws IOException {
        var id = ResourceLocation.withDefaultNamespace("font/" + name + ".zip");
        try (var zip = new ZipInputStream(resources.open(id))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!entry.getName().endsWith(".hex")) {
                    continue;
                }
                var reader = new BufferedReader(new InputStreamReader(zip, StandardCharsets.US_ASCII));
                for (String line; (line = reader.readLine()) != null;) {
                    int split = line.indexOf(':');
                    if (split >= 4 && split <= 6 && (line.length() - split - 1 == 32 || line.length() - split - 1 == 64)) {
                        unicode.put(Integer.parseInt(line, 0, split, 16), HexFormat.of().parseHex(line, split + 1, line.length()));
                    }
                }
            }
        }
    }

    private void loadAscii(ResourceManager resources) throws IOException {
        var id = ResourceLocation.withDefaultNamespace("textures/font/ascii.png");
        try (var stream = resources.open(id); var image = NativeImage.read(stream)) {
            if (image.getWidth() != 128 || image.getHeight() != 128) {
                return;
            }
            for (int cp = 33; cp <= 126; cp++) {
                byte[] rows = new byte[8];
                for (int y = 0; y < 8; y++) {
                    for (int x = 0; x < 8; x++) {
                        if ((image.getPixelRGBA(cp % 16 * 8 + x, cp / 16 * 8 + y) >>> 24) != 0) {
                            rows[y] |= (byte) (128 >> x);
                        }
                    }
                }
                bitmap.put(cp, path(rows, 8, 2));
            }
        }
    }

    private JsonArray lookup(int cp) {
        if (cp == ' ' || cp == 0x3000) {
            return path(new byte[0], cp == ' ' ? 8 : 16, 1);
        }
        var glyph = bitmap.get(cp);
        if (glyph != null) {
            return glyph;
        }
        byte[] rows = unicode.get(cp);
        if (rows == null) {
            return null;
        }
        glyph = path(rows, rows.length / 2, 1);
        if (bitmap.size() < 4096) {
            bitmap.put(cp, glyph);
        }
        return glyph;
    }

    static JsonArray path(byte[] rows, int width, int scale) {
        int right = 0;
        var d = new StringBuilder();
        for (int y = 0; y < rows.length * 8 / width; y++) {
            int start = -1;
            for (int x = 0; x <= width; x++) {
                boolean lit = x < width && (rows[(y * width + x) / 8] & (128 >> (x % 8))) != 0;
                if (lit && start < 0) {
                    start = x;
                } else if (!lit && start >= 0) {
                    int length = (x - start) * scale;
                    d.append('M').append(start * scale).append(' ').append(y * scale)
                            .append('h').append(length).append('v').append(scale).append('h').append(-length).append('z');
                    right = Math.max(right, x);
                    start = -1;
                }
            }
        }
        var glyph = new JsonArray();
        glyph.add(scale == 2 ? (right + 1) * scale : width);
        glyph.add(d.toString());
        return glyph;
    }
}
