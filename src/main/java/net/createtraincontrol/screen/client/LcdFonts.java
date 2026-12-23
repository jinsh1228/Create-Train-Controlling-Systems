package net.createtraincontrol.screen.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.createtraincontrol.screen.ScreenDocument;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Fonts resource packs put in {@code assets/<namespace>/lcd_fonts/} as TrueType or OpenType files. A screen's settings
 * pick them by role in {@code "fonts": {"<role>": "<namespace>:<name>"}}; the chosen font is added to the screen's
 * document as {@code @font-face} with the family {@code trainlcd-<role>}, so a screen writes for instance
 * {@code font-family: "trainlcd-rows", "LCD Sans JP"} and falls back to its own font when none is chosen or found.
 * The renderer reads fonts only as data URLs, which keeps it away from files and the network.
 */
public final class LcdFonts {
    public static final String FOLDER = "lcd_fonts";
    /** Same limit as for a font a screen embeds itself. */
    public static final int MAX_BYTES = 4 * 1024 * 1024;
    public static final int MAX_ROLES = 4;
    public static final Pattern ROLE = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,31}");
    private static final Pattern HEAD = Pattern.compile("<head(\\s[^>]*)?>", Pattern.CASE_INSENSITIVE);
    private static final String BUNDLED_NOTO = "crt-lcd-font:noto-sans-jp-bold";
    /** Base64 of each font read so far, or null for one that cannot be used; cleared on resource reload. */
    private static final Map<ResourceLocation, String> loaded = new HashMap<>();
    private static String bundledNotoUrl;

    private LcdFonts() {}

    /** Restores the bundled CSS font URL before rendering or publishing a local screen. */
    public static String withBundledFont(ScreenDocument document) throws IOException {
        // Designs copied from a bundled screen before 0.2.3 carry the marker's old name.
        String html = document.html().replace("cfs-lcd-font:", "crt-lcd-font:");
        int start = html.indexOf(BUNDLED_NOTO);
        if (start < 0) {
            return html;
        }
        String url = bundledNoto();
        int end = start + BUNDLED_NOTO.length();
        if (document.size() - BUNDLED_NOTO.length() + url.length() > ScreenDocument.MAX_BYTES
                || html.indexOf(BUNDLED_NOTO, end) >= 0) {
            throw new IOException("LCD screen exceeds 4 MiB with its bundled font");
        }
        return html.substring(0, start) + url + html.substring(end);
    }

    private static synchronized String bundledNoto() throws IOException {
        if (bundledNotoUrl == null) {
            try (var font = LcdFonts.class.getResourceAsStream("/assets/create_real_trains/font/noto-sans-jp-bold.ttf")) {
                if (font == null) {
                    throw new IOException("Missing bundled LCD font noto-sans-jp-bold.ttf");
                }
                byte[] bytes = font.readNBytes(MAX_BYTES + 1);
                if (bytes.length == 0 || bytes.length > MAX_BYTES) {
                    throw new IOException("Invalid size for bundled LCD font noto-sans-jp-bold.ttf");
                }
                bundledNotoUrl = "data:font/ttf;base64," + Base64.getEncoder().encodeToString(bytes);
            }
        }
        return bundledNotoUrl;
    }

    /** The fonts the loaded resource packs offer, by ID such as {@code mypack:maru_gothic}, in name order. */
    public static List<ResourceLocation> available() {
        return Minecraft.getInstance().getResourceManager()
                .listResources(FOLDER, path -> path.getPath().endsWith(".ttf") || path.getPath().endsWith(".otf"))
                .keySet().stream()
                .map(LcdFonts::id)
                .distinct()
                .sorted()
                .toList();
    }

    /** {@code assets/ns/lcd_fonts/name.ttf} is the font {@code ns:name}. */
    private static ResourceLocation id(ResourceLocation file) {
        String path = file.getPath().substring(FOLDER.length() + 1);
        return file.withPath(path.substring(0, path.lastIndexOf('.')));
    }

    /** The document with the fonts its settings choose; unchanged when they choose none that loads. */
    public static String apply(String html, String data) {
        String faces = faces(data);
        if (faces.isEmpty()) return html;
        String style = "<style>" + faces + "</style>";
        // Before a doctype the style would put the document in quirks mode, so it goes into the head when there is one.
        var head = HEAD.matcher(html);
        return head.find() ? html.substring(0, head.end()) + style + html.substring(head.end()) : style + html;
    }

    static String faces(String data) {
        JsonElement fonts;
        try {
            fonts = JsonParser.parseString(data).getAsJsonObject().get("fonts");
        } catch (RuntimeException exception) {
            return "";
        }
        if (fonts == null || !fonts.isJsonObject()) return "";
        var css = new StringBuilder();
        int roles = 0;
        for (var entry : fonts.getAsJsonObject().entrySet()) {
            if (roles == MAX_ROLES) break;
            if (!ROLE.matcher(entry.getKey()).matches() || !entry.getValue().isJsonPrimitive()) continue;
            ResourceLocation id = ResourceLocation.tryParse(entry.getValue().getAsString());
            String source = id == null ? null : load(id);
            if (source == null) continue;
            roles++;
            // A weight range keeps the renderer from making a bold face out of the font for bold text.
            css.append("@font-face{font-family:\"trainlcd-").append(entry.getKey()).append("\";font-weight:1 1000;src:")
                    .append(source).append('}');
        }
        return css.toString();
    }

    /** The font as a CSS {@code src} value, {@code url(data:...) format(...)}, or null when it cannot be used. */
    private static synchronized String load(ResourceLocation id) {
        if (loaded.containsKey(id)) return loaded.get(id);
        String font = null;
        var manager = Minecraft.getInstance().getResourceManager();
        for (String type : new String[] {"ttf", "otf"}) {
            var resource = manager.getResource(id.withPath(FOLDER + "/" + id.getPath() + "." + type));
            if (resource.isEmpty()) continue;
            try (var input = resource.get().open()) {
                byte[] bytes = input.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) {
                    LogUtils.getLogger().warn("LCD font {} is larger than 4 MiB", id);
                    break;
                }
                // The renderer reads a data URL font only with the unquoted format keyword.
                boolean truetype = type.equals("ttf");
                font = "url(data:font/" + type + ";base64," + Base64.getEncoder().encodeToString(bytes)
                        + ") format(" + (truetype ? "truetype" : "opentype") + ")";
            } catch (IOException exception) {
                LogUtils.getLogger().warn("Cannot read LCD font {}: {}", id, exception.getMessage());
            }
            break;
        }
        if (loaded.size() >= 32) loaded.clear();
        loaded.put(id, font);
        return font;
    }

    public static synchronized void clear() {
        loaded.clear();
    }
}
