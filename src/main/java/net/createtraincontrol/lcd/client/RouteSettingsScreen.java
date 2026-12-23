package net.createtraincontrol.lcd.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.createtraincontrol.screen.DisplayContent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class RouteSettingsScreen extends Screen {
    private static final int ROWS = 3;
    private static final String[] STATION_FIELDS = {"name", "kana", "en", "code"};
    private static final String WEST_VISION = "create_train_controlling_systems:west_vision";
    private static final Set<String> ROUTE_SCREENS = Set.of("create_train_controlling_systems:keihin_tohoku", WEST_VISION);
    private final LcdScreen editor;
    private final JsonObject original;
    private final boolean route;
    private final boolean westVision;
    private final List<JsonElement> stations = new ArrayList<>();
    private final List<EditBox[]> rowFields = new ArrayList<>();
    private String destination;
    private String service;
    private String color;
    private String letter;
    private EditBox colorField;
    private Component error;
    private int page;
    private int left;
    private int top;
    private int panelWidth;

    RouteSettingsScreen(LcdScreen editor) {
        super(label("title"));
        this.editor = editor;
        var content = editor.selectedContent();
        original = JsonParser.parseString(content.data()).getAsJsonObject();
        route = ROUTE_SCREENS.contains(content.screen());
        westVision = content.screen().equals(WEST_VISION);
        destination = text(original, "destination");
        service = text(original, route ? "type" : "service");
        var line = original.has("line") && original.get("line").isJsonObject()
                ? original.getAsJsonObject("line") : new JsonObject();
        color = text(line, "color");
        letter = text(line, "letter");
        var saved = original.get("stations");
        if (saved != null) {
            if (saved.isJsonArray()) saved.getAsJsonArray().forEach(value -> stations.add(value.deepCopy()));
            else stations.add(saved.deepCopy());
        }
    }

    static boolean supports(String id) {
        return id.equals("create_train_controlling_systems:welcome") || ROUTE_SCREENS.contains(id);
    }

    static Component label(String key, Object... arguments) {
        return Component.translatable("create_train_controlling_systems.lcd.route." + key, arguments);
    }

    private static String text(JsonObject object, String key) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    @Override
    protected void init() {
        panelWidth = Math.min(500, width - 12);
        left = (width - panelWidth) / 2;
        top = (height - 236) / 2;
        rowFields.clear();
        int half = (panelWidth - 30) / 2;
        var destinationField = field(left + 12, top + 36, half, "destination", destination, 256,
                value -> destination = value);
        destinationField.setTooltip(Tooltip.create(label(route ? "destination_hint" : "welcome_destination_hint")));
        var serviceField = field(left + 18 + half, top + 36, half, "service", service, 256, value -> service = value);
        serviceField.setTooltip(Tooltip.create(label(route ? "service_hint" : "automatic")));
        if (route) {
            colorField = field(left + 12, top + 68, half, "color", color, 9, value -> color = value);
            colorField.setTooltip(Tooltip.create(label("color_hint")));
            var letterField = field(left + 18 + half, top + 68, half, "letter", letter, 8, value -> letter = value);
            letterField.setTooltip(Tooltip.create(label("letter_hint")));
            int columnWidth = (panelWidth - 46) / STATION_FIELDS.length;
            for (int row = 0; row < ROWS; row++) {
                int index = page * ROWS + row;
                if (index >= stations.size()) break;
                var fields = new EditBox[STATION_FIELDS.length];
                for (int column = 0; column < STATION_FIELDS.length; column++) {
                    String key = STATION_FIELDS[column];
                    var saved = stations.get(index);
                    String value = saved.isJsonObject() ? text(saved.getAsJsonObject(), key) : "";
                    fields[column] = field(left + 12 + column * columnWidth, top + 119 + row * 21,
                            columnWidth - 5, "station." + key, value, 128, updated -> {
                                if (!stations.get(index).isJsonObject()) stations.set(index, new JsonObject());
                                setText(stations.get(index).getAsJsonObject(), key, updated);
                            });
                }
                rowFields.add(fields);
                addRenderableWidget(Button.builder(Component.literal("-"), button -> {
                    stations.remove(index);
                    page = Math.min(page, lastPage());
                    error = null;
                    rebuildWidgets();
                }).bounds(left + panelWidth - 30, top + 118 + row * 21, 18, 16)
                        .tooltip(Tooltip.create(label("remove_station"))).build());
            }
            var previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> changePage(-1))
                    .bounds(left + 12, top + 182, 23, 16).build());
            var next = addRenderableWidget(Button.builder(Component.literal(">"), button -> changePage(1))
                    .bounds(left + 37, top + 182, 23, 16).build());
            previous.active = page > 0;
            next.active = page < lastPage();
            var add = addRenderableWidget(Button.builder(label("add_station"), button -> {
                stations.add(new JsonObject());
                page = lastPage();
                error = null;
                rebuildWidgets();
            }).bounds(left + panelWidth - 92, top + 182, 80, 16).build());
            add.active = stations.size() < 64;
        }
        addRenderableWidget(Button.builder(label("apply"), button -> apply())
                .bounds(left + panelWidth - 144, top + 211, 62, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(left + panelWidth - 76, top + 211, 64, 18).build());
    }

    private EditBox field(int x, int y, int width, String key, String value, int limit,
                          java.util.function.Consumer<String> changed) {
        var field = new EditBox(font, x, y, width, 14, label(key));
        field.setMaxLength(limit);
        field.setValue(value);
        field.setResponder(updated -> {
            changed.accept(updated);
            error = null;
        });
        return addRenderableWidget(field);
    }

    private int lastPage() {
        return Math.max(0, stations.size() - 1) / ROWS;
    }

    private void changePage(int direction) {
        page += direction;
        rebuildWidgets();
    }

    private static void setText(JsonObject object, String key, String value) {
        if (value.isEmpty()) object.remove(key);
        else object.addProperty(key, value);
    }

    private void apply() {
        if (!validText(destination, 256) || !validText(service, 256) || route && !validText(letter, 8)) {
            error = label("invalid_text");
            return;
        }
        if (route && !color.isEmpty() && !color.matches("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")) {
            error = label("invalid_color");
            setFocused(colorField);
            return;
        }
        if (route) {
            if (stations.size() > 64) {
                error = label("station_limit");
                return;
            }
            for (int i = 0; i < stations.size(); i++) {
                var value = stations.get(i);
                if (!value.isJsonObject() || text(value.getAsJsonObject(), "name").isBlank()) {
                    stationError(i, 0, label("missing_name", i + 1));
                    return;
                }
                var row = value.getAsJsonObject();
                for (int column = 0; column < STATION_FIELDS.length; column++) {
                    String key = STATION_FIELDS[column];
                    var property = row.get(key);
                    if (property != null && (!property.isJsonPrimitive() || !property.getAsJsonPrimitive().isString()
                            || property.getAsString().length() > 128 || property.getAsString().chars().anyMatch(Character::isISOControl))) {
                        stationError(i, column, label("invalid_station", i + 1, label("station." + key)));
                        return;
                    }
                }
            }
        }
        var data = original.deepCopy();
        setText(data, "destination", destination);
        setText(data, route ? "type" : "service", service);
        if (route) {
            var line = data.has("line") && data.get("line").isJsonObject() ? data.getAsJsonObject("line") : new JsonObject();
            setText(line, "color", color);
            setText(line, "letter", letter);
            if (line.isEmpty()) data.remove("line");
            else data.add("line", line);
            if (stations.isEmpty()) data.remove("stations");
            else {
                var list = new JsonArray();
                stations.forEach(station -> list.add(station.deepCopy()));
                data.add("stations", list);
            }
        }
        try {
            error = editor.setSelectedData(data.toString());
            if (error == null) onClose();
        } catch (IllegalArgumentException exception) {
            error = label("invalid_data", DisplayContent.MAX_DATA / 1024);
        }
    }

    private static boolean validText(String value, int maximum) {
        return value.length() <= maximum && value.chars().noneMatch(Character::isISOControl);
    }

    private void stationError(int index, int column, Component message) {
        page = index / ROWS;
        error = message;
        rebuildWidgets();
        setFocused(rowFields.get(index % ROWS)[column]);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(left, top, left + panelWidth, top + 236, 0xff565c62);
        graphics.renderOutline(left, top, panelWidth, 236, 0xffaab1b6);
        graphics.fill(left + 5, top + 5, left + panelWidth - 5, top + 21, 0xff292e33);
        graphics.drawString(font, title, left + 12, top + 9, 0xffedf0ed);
        int half = (panelWidth - 30) / 2;
        graphics.drawString(font, label("destination"), left + 12, top + 25, 0xffc4ccd1);
        graphics.drawString(font, label("service"), left + 18 + half, top + 25, 0xffc4ccd1);
        if (route) {
            graphics.drawString(font, label("color"), left + 12, top + 57, 0xffc4ccd1);
            graphics.drawString(font, label("letter"), left + 18 + half, top + 57, 0xffc4ccd1);
            graphics.drawString(font, label("stations"), left + 12, top + 91, 0xffe3b765);
            int columnWidth = (panelWidth - 46) / STATION_FIELDS.length;
            for (int column = 0; column < STATION_FIELDS.length; column++) {
                graphics.drawString(font, label("station." + STATION_FIELDS[column]), left + 12 + column * columnWidth, top + 108, 0xffc4ccd1);
            }
            if (stations.isEmpty()) graphics.drawCenteredString(font, label(westVision ? "default_stations_west" : "default_stations"), width / 2, top + 143, 0xffc4ccd1);
            graphics.drawString(font, (page + 1) + " / " + (lastPage() + 1), left + 65, top + 186, 0xffedf0ed);
        } else {
            graphics.drawWordWrap(font, label("automatic"), left + 12, top + 69, panelWidth - 24, 0xffc4ccd1);
        }
        if (error != null) {
            graphics.enableScissor(left + 12, top + 202, left + panelWidth - 154, top + 234);
            graphics.drawWordWrap(font, error, left + 12, top + 202, panelWidth - 166, 0xffffad8d);
            graphics.disableScissor();
        }
    }

    @Override public void onClose() { minecraft.setScreen(editor); }
    @Override public boolean isPauseScreen() { return false; }
}
