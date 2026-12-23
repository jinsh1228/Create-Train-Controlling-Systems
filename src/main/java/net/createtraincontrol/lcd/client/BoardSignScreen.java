package net.createtraincontrol.lcd.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.createtraincontrol.screen.DisplayContent;
import net.createtraincontrol.lcd.ScreenSettings;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Signage of a JR East style departure board that Railways Navigator cannot supply: the platform's line name, English
 * name, symbol and colour, the direction, English names and numbers of stations, and English names of train types.
 * Blank fields fall back to Navigator; the departures themselves always come from Navigator. The display tab picks fonts
 * from resource packs and, on the JR West board, whether the display shows the whole board, only its header or only its
 * LED rows. The signage, fonts included, can be saved as presets on this computer.
 */
public final class BoardSignScreen extends Screen {
    private static final int HEIGHT = 236;
    private static final int ROWS = 5;
    private static final String[] TABS = {"line", "stations", "services", "through", "display", "presets"};
    private static final String[] ROLES = {"heading", "headingEn", "rows"};
    private static final String[] PARTS = {"", "sign", "led"};
    private final LcdScreen editor;
    private final JsonObject original;
    private final BoardSignPresets presets;
    private String lineName;
    private String lineEn;
    private String letter;
    private String color;
    private String direction;
    private String directionEn;
    private String platform;
    private final List<String[]> stations = new ArrayList<>();
    private final List<String[]> services = new ArrayList<>();
    private final List<String[]> through = new ArrayList<>();
    /** The chosen font of each of {@link #ROLES}, blank for the screen's own. */
    private final java.util.Map<String, String> fonts = new java.util.HashMap<>();
    /** The part of a split board shown, blank for all of it. */
    private String part;
    /** Departures a list board shows, 0 for its own count. */
    private int rows = -1;
    private List<String> available = List.of();
    private List<BoardSignPresets.Preset> saved = List.of();
    private String presetName = "";
    private int tab;
    private int page;
    private Component status;
    private boolean failed;
    private int left;
    private int top;
    private int panelWidth;

    public BoardSignScreen(LcdScreen editor) {
        super(label("title"));
        this.editor = editor;
        original = JsonParser.parseString(editor.selectedContent().data()).getAsJsonObject();
        presets = new BoardSignPresets(net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath());
        read(original);
        reloadPresets();
    }

    static boolean supports(String screen) {
        return ScreenSettings.SIGNED_BOARDS.contains(screen);
    }

    static Component label(String key, Object... arguments) {
        return Component.translatable("create_train_controlling_systems.lcd.board." + key, arguments);
    }

    /** Opens on the given tab, for the client check. */
    public void showTab(String name) {
        for (int i = 0; i < TABS.length; i++) {
            if (TABS[i].equals(name)) tab = i;
        }
        page = 0;
        rebuildWidgets();
    }

    private static String text(JsonObject object, String key) {
        var value = object == null ? null : object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private void read(JsonObject data) {
        var line = data.has("line") && data.get("line").isJsonObject() ? data.getAsJsonObject("line") : new JsonObject();
        lineName = text(line, "name");
        lineEn = text(line, "en");
        letter = text(line, "letter");
        color = text(line, "color");
        direction = text(data, "direction");
        directionEn = text(data, "directionEn");
        platform = text(data, "platform");
        var chosen = data.has("fonts") && data.get("fonts").isJsonObject() ? data.getAsJsonObject("fonts") : null;
        for (String role : ROLES) fonts.put(role, text(chosen, role));
        if (part == null) part = text(data, "part");
        if (rows < 0) rows = data.has("rows") && data.get("rows").isJsonPrimitive() && data.getAsJsonPrimitive("rows").isNumber()
                ? data.get("rows").getAsInt() : 0;
        stations.clear();
        services.clear();
        through.clear();
        for (var item : array(data, "through")) {
            through.add(new String[] {text(item, "letter"), text(item, "color")});
        }
        for (var item : array(data, "stations")) {
            stations.add(new String[] {text(item, "name"), text(item, "en"), text(item, "number")});
        }
        for (var item : array(data, "services")) {
            services.add(new String[] {text(item, "name"), text(item, "en")});
        }
    }

    private static List<JsonObject> array(JsonObject data, String key) {
        var result = new ArrayList<JsonObject>();
        if (data.has(key) && data.get(key).isJsonArray()) {
            for (JsonElement element : data.getAsJsonArray(key)) {
                if (element.isJsonObject()) result.add(element.getAsJsonObject());
            }
        }
        return result;
    }

    /** The signage as settings JSON keys; blank fields and rows without a name are left out. */
    private JsonObject signage() {
        var result = new JsonObject();
        var line = new JsonObject();
        put(line, "name", lineName);
        put(line, "en", lineEn);
        put(line, "letter", letter);
        put(line, "color", color);
        if (!line.isEmpty()) result.add("line", line);
        put(result, "direction", direction);
        put(result, "directionEn", directionEn);
        put(result, "platform", platform);
        var stationList = rows(stations, "name", "en", "number");
        if (!stationList.isEmpty()) result.add("stations", stationList);
        var serviceList = rows(services, "name", "en");
        if (!serviceList.isEmpty()) result.add("services", serviceList);
        var throughList = rows(through, "letter", "color");
        if (!throughList.isEmpty()) result.add("through", throughList);
        var fontList = new JsonObject();
        for (String role : ROLES) put(fontList, role, fonts.get(role));
        if (!fontList.isEmpty()) result.add("fonts", fontList);
        return result;
    }

    private static JsonArray rows(List<String[]> rows, String... keys) {
        var result = new JsonArray();
        for (var row : rows) {
            if (row[0].isBlank()) continue;
            var object = new JsonObject();
            for (int i = 0; i < keys.length; i++) put(object, keys[i], row[i]);
            result.add(object);
        }
        return result;
    }

    private static void put(JsonObject object, String key, String value) {
        String text = value == null ? "" : value.strip();
        if (!text.isEmpty()) object.addProperty(key, text);
    }

    private void reloadPresets() {
        try {
            saved = presets.list();
        } catch (IOException exception) {
            saved = List.of();
            report(label("preset.error", exception.getMessage()), true);
        }
    }

    private void report(Component message, boolean error) {
        status = message;
        failed = error;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(380, width - 12);
        available = net.createtraincontrol.screen.client.LcdFonts.available().stream().map(Object::toString).toList();
        left = (width - panelWidth) / 2;
        top = (height - HEIGHT) / 2;
        int tabWidth = (panelWidth - 24) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            var button = addRenderableWidget(Button.builder(label("tab." + TABS[i]), b -> {
                tab = index;
                page = 0;
                rebuildWidgets();
            }).bounds(left + 12 + i * tabWidth, top + 26, tabWidth - 2, 16).build());
            button.active = i != tab;
        }
        switch (TABS[tab]) {
            case "line" -> lineTab();
            case "stations" -> rowTab(stations, new String[] {"station.name", "station.en", "station.number"},
                    new int[] {ScreenSettings.MAX_SIGN, ScreenSettings.MAX_SIGN, ScreenSettings.MAX_NUMBER},
                    new double[] {0.42, 0.42, 0.16}, ScreenSettings.MAX_STATIONS, "add_station");
            case "services" -> rowTab(services, new String[] {"service.name", "service.en"},
                    new int[] {ScreenSettings.MAX_SIGN, ScreenSettings.MAX_SIGN}, new double[] {0.4, 0.6},
                    ScreenSettings.MAX_SERVICES, "add_service");
            case "through" -> rowTab(through, new String[] {"through.letter", "through.color"},
                    new int[] {ScreenSettings.MAX_LETTER, 9}, new double[] {0.3, 0.7}, ScreenSettings.MAX_THROUGH, "add_through");
            case "display" -> displayTab();
            default -> presetTab();
        }
        addRenderableWidget(Button.builder(label("apply"), button -> apply())
                .bounds(left + panelWidth - 144, top + HEIGHT - 24, 62, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(left + panelWidth - 76, top + HEIGHT - 24, 64, 18).build());
    }

    private void lineTab() {
        int half = (panelWidth - 30) / 2;
        field(left + 12, top + 62, half, "line", lineName, ScreenSettings.MAX_SIGN, value -> lineName = value);
        field(left + 18 + half, top + 62, half, "line_en", lineEn, ScreenSettings.MAX_SIGN, value -> lineEn = value);
        field(left + 12, top + 96, panelWidth - 24, "direction", direction, ScreenSettings.MAX_SIGN, value -> direction = value);
        field(left + 12, top + 130, panelWidth - 24, "direction_en", directionEn, ScreenSettings.MAX_SIGN, value -> directionEn = value);
        field(left + 12, top + 164, 60, "letter", letter, ScreenSettings.MAX_LETTER, value -> letter = value)
                .setTooltip(Tooltip.create(label("letter_hint")));
        field(left + 80, top + 164, 70, "color", color, 9, value -> color = value)
                .setTooltip(Tooltip.create(label("color_hint")));
        field(left + 158, top + 164, 50, "platform", platform, ScreenSettings.MAX_NUMBER, value -> platform = value)
                .setTooltip(Tooltip.create(label("platform_hint")));
    }

    /** One button per font role that steps through the screen's own font and the fonts of the resource packs. */
    private void displayTab() {
        for (int i = 0; i < ROLES.length; i++) {
            String role = ROLES[i];
            String chosen = fonts.get(role);
            addRenderableWidget(Button.builder(fontName(chosen), button -> {
                int next = available.indexOf(fonts.get(role)) + 1;
                fonts.put(role, next < available.size() ? available.get(next) : "");
                rebuildWidgets();
            }).bounds(left + 120, top + 50 + i * 21, panelWidth - 132, 16).tooltip(Tooltip.create(label("font_hint"))).build());
        }
        if (ScreenSettings.SPLIT_BOARDS.contains(editor.selectedContent().screen())) {
            addRenderableWidget(Button.builder(label("part." + (part.isEmpty() ? "all" : part)), button -> {
                part = PARTS[(java.util.Arrays.asList(PARTS).indexOf(part) + 1) % PARTS.length];
                rebuildWidgets();
            }).bounds(left + 120, top + 120, panelWidth - 132, 16).tooltip(Tooltip.create(label("part_hint"))).build());
        }
        if (ScreenSettings.LIST_BOARDS.contains(editor.selectedContent().screen())) {
            addRenderableWidget(Button.builder(rows == 0 ? label("rows.auto") : Component.literal(String.valueOf(rows)), button -> {
                rows = rows == 0 ? ScreenSettings.MIN_ROWS : rows >= ScreenSettings.MAX_ROWS ? 0 : rows + (hasShiftDown() ? 4 : 1);
                rows = Math.min(rows, ScreenSettings.MAX_ROWS);
                rebuildWidgets();
            }).bounds(left + 120, top + 120, panelWidth - 132, 16).tooltip(Tooltip.create(label("rows_hint"))).build());
        }
    }

    /** A font that is no longer in any resource pack still shows, so the setting is not lost by looking at it. */
    private static Component fontName(String id) {
        return id == null || id.isEmpty() ? label("font.default") : Component.literal(id);
    }

    private void rowTab(List<String[]> rows, String[] keys, int[] limits, double[] shares, int max, String add) {
        int usable = panelWidth - 48;
        for (int row = 0; row < ROWS; row++) {
            int index = page * ROWS + row;
            if (index >= rows.size()) break;
            int x = left + 12;
            for (int column = 0; column < keys.length; column++) {
                int column1 = column;
                int width = (int) (usable * shares[column]) - 4;
                field(x, top + 62 + row * 21, width, keys[column], rows.get(index)[column], limits[column],
                        value -> rows.get(index)[column1] = value);
                x += width + 4;
            }
            addRenderableWidget(Button.builder(Component.literal("-"), button -> {
                rows.remove(index);
                page = Math.min(page, lastPage(rows));
                rebuildWidgets();
            }).bounds(left + panelWidth - 30, top + 61 + row * 21, 18, 16).tooltip(Tooltip.create(label("remove"))).build());
        }
        pager(rows);
        var button = addRenderableWidget(Button.builder(label(add), b -> {
            rows.add(new String[keys.length]);
            java.util.Arrays.fill(rows.getLast(), "");
            page = lastPage(rows);
            rebuildWidgets();
        }).bounds(left + panelWidth - 104, top + 168, 92, 16).build());
        button.active = rows.size() < max;
    }

    private void pager(List<?> rows) {
        var previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> {
            page--;
            rebuildWidgets();
        }).bounds(left + 12, top + 168, 23, 16).build());
        var next = addRenderableWidget(Button.builder(Component.literal(">"), button -> {
            page++;
            rebuildWidgets();
        }).bounds(left + 37, top + 168, 23, 16).build());
        previous.active = page > 0;
        next.active = page < lastPage(rows);
    }

    private static int lastPage(List<?> rows) {
        return Math.max(0, rows.size() - 1) / ROWS;
    }

    private void presetTab() {
        field(left + 12, top + 62, panelWidth - 104, "preset.name", presetName, BoardSignPresets.MAX_NAME, value -> presetName = value);
        addRenderableWidget(Button.builder(label("preset.save"), button -> savePreset())
                .bounds(left + panelWidth - 86, top + 61, 74, 16).build());
        for (int row = 0; row < ROWS; row++) {
            int index = page * ROWS + row;
            if (index >= saved.size()) break;
            var preset = saved.get(index);
            addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(preset.name(), panelWidth - 110)), button -> {
                read(preset.signage());
                presetName = preset.name();
                report(label("preset.loaded", preset.name()), false);
                rebuildWidgets();
            }).bounds(left + 12, top + 84 + row * 17, panelWidth - 104, 16).tooltip(Tooltip.create(label("preset.load"))).build());
            addRenderableWidget(Button.builder(label("preset.delete"), button -> {
                try {
                    presets.delete(preset.name());
                    report(label("preset.deleted", preset.name()), false);
                } catch (IOException exception) {
                    report(label("preset.error", exception.getMessage()), true);
                }
                reloadPresets();
                page = Math.min(page, lastPage(saved));
                rebuildWidgets();
            }).bounds(left + panelWidth - 86, top + 84 + row * 17, 74, 16).build());
        }
        pager(saved);
    }

    private void savePreset() {
        String name = presetName.strip();
        if (name.isEmpty()) {
            report(label("preset.no_name"), true);
            return;
        }
        if (!validColor()) return;
        try {
            presets.save(new BoardSignPresets.Preset(name, signage()));
            report(label("preset.saved", name), false);
        } catch (IOException | IllegalArgumentException exception) {
            report(saved.size() >= BoardSignPresets.MAX_PRESETS ? label("preset.full", BoardSignPresets.MAX_PRESETS)
                    : label("preset.error", exception.getMessage()), true);
        }
        reloadPresets();
        rebuildWidgets();
    }

    private boolean validColor() {
        boolean valid = colorOk(color) && through.stream().allMatch(row -> row[0].isBlank() || colorOk(row[1]));
        if (!valid) report(label("invalid_color"), true);
        return valid;
    }

    private static boolean colorOk(String value) {
        return value == null || value.isBlank() || value.strip().matches("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?");
    }

    private EditBox field(int x, int y, int width, String key, String value, int max, Consumer<String> responder) {
        var box = new EditBox(font, x, y, width, 14, label(key));
        box.setMaxLength(max);
        box.setValue(value == null ? "" : value);
        box.setResponder(responder);
        return addRenderableWidget(box);
    }

    private void apply() {
        if (!validColor()) return;
        var data = original.deepCopy();
        for (var key : ScreenSettings.SIGNAGE) data.remove(key);
        signage().entrySet().forEach(entry -> data.add(entry.getKey(), entry.getValue()));
        data.remove("part");
        if (!part.isEmpty() && ScreenSettings.SPLIT_BOARDS.contains(editor.selectedContent().screen())) data.addProperty("part", part);
        data.remove("rows");
        if (rows > 0 && ScreenSettings.LIST_BOARDS.contains(editor.selectedContent().screen())) data.addProperty("rows", rows);
        try {
            new DisplayContent(editor.selectedContent().screen(), data.toString());
        } catch (IllegalArgumentException tooLarge) {
            report(label("too_large", DisplayContent.MAX_DATA), true);
            return;
        }
        var failure = editor.setSelectedData(data.toString());
        if (failure == null) onClose();
        else report(failure, true);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(left, top, left + panelWidth, top + HEIGHT, 0xff565c62);
        graphics.renderOutline(left, top, panelWidth, HEIGHT, 0xffaab1b6);
        graphics.fill(left + 5, top + 5, left + panelWidth - 5, top + 21, 0xff292e33);
        graphics.drawString(font, title, left + 12, top + 9, 0xffedf0ed);
        int ink = 0xffc4ccd1;
        switch (TABS[tab]) {
            case "line" -> {
                int half = (panelWidth - 30) / 2;
                graphics.drawString(font, label("line"), left + 12, top + 51, ink);
                graphics.drawString(font, label("line_en"), left + 18 + half, top + 51, ink);
                graphics.drawString(font, label("direction"), left + 12, top + 85, ink);
                graphics.drawString(font, label("direction_en"), left + 12, top + 119, ink);
                graphics.drawString(font, label("letter"), left + 12, top + 153, ink);
                graphics.drawString(font, label("color"), left + 80, top + 153, ink);
                graphics.drawString(font, label("platform"), left + 158, top + 153, ink);
                note(graphics, label("hint"), left + 216, top + 152);
            }
            case "stations" -> {
                columns(graphics, new String[] {"station.name", "station.en", "station.number"}, new double[] {0.42, 0.42, 0.16});
                rowsFooter(graphics, stations, ScreenSettings.MAX_STATIONS, "stations_hint");
            }
            case "services" -> {
                columns(graphics, new String[] {"service.name", "service.en"}, new double[] {0.4, 0.6});
                rowsFooter(graphics, services, ScreenSettings.MAX_SERVICES, "services_hint");
            }
            case "through" -> {
                columns(graphics, new String[] {"through.letter", "through.color"}, new double[] {0.3, 0.7});
                rowsFooter(graphics, through, ScreenSettings.MAX_THROUGH, "through_hint");
            }
            case "display" -> {
                for (int i = 0; i < ROLES.length; i++) graphics.drawString(font, label("font." + ROLES[i]), left + 12, top + 54 + i * 21, ink);
                if (ScreenSettings.SPLIT_BOARDS.contains(editor.selectedContent().screen())) {
                    graphics.drawString(font, label("part"), left + 12, top + 124, ink);
                }
                if (ScreenSettings.LIST_BOARDS.contains(editor.selectedContent().screen())) {
                    graphics.drawString(font, label("rows"), left + 12, top + 124, ink);
                }
                if (status == null) note(graphics, available.isEmpty() ? label("font.none") : label("display_hint"), left + 12, top + 146);
            }
            default -> {
                graphics.drawString(font, label("preset.name"), left + 12, top + 51, ink);
                if (saved.isEmpty()) graphics.drawCenteredString(font, label("preset.empty"), width / 2, top + 110, ink);
                graphics.drawString(font, (page + 1) + " / " + (lastPage(saved) + 1), left + 65, top + 172, 0xffedf0ed);
            }
        }
        if (status != null) note(graphics, status, left + 12, top + 190, failed ? 0xffffb4a8 : 0xffd8f0c8);
    }

    private void columns(GuiGraphics graphics, String[] keys, double[] shares) {
        int x = left + 12;
        for (int column = 0; column < keys.length; column++) {
            graphics.drawString(font, label(keys[column]), x, top + 51, 0xffc4ccd1);
            x += (int) ((panelWidth - 48) * shares[column]);
        }
    }

    private void rowsFooter(GuiGraphics graphics, List<String[]> rows, int max, String hint) {
        graphics.drawString(font, (page + 1) + " / " + (lastPage(rows) + 1) + "  (" + rows.size() + "/" + max + ")",
                left + 65, top + 172, 0xffedf0ed);
        if (rows.isEmpty()) graphics.drawCenteredString(font, label("empty_rows"), width / 2, top + 100, 0xffc4ccd1);
        if (status == null) note(graphics, label(hint), left + 12, top + 190);
    }

    private void note(GuiGraphics graphics, Component text, int x, int y) {
        note(graphics, text, x, y, 0xffc4ccd1);
    }

    private void note(GuiGraphics graphics, Component text, int x, int y, int color) {
        int right = left + panelWidth - 12;
        int bottom = y >= top + 190 ? top + HEIGHT - 28 : top + 188;
        graphics.enableScissor(x, y, right, bottom);
        graphics.drawWordWrap(font, text, x, y, right - x, color);
        graphics.disableScissor();
    }

    @Override public void onClose() { minecraft.setScreen(editor); }
    @Override public boolean isPauseScreen() { return false; }
}
