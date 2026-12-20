package net.createtraincontrol.lcd.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.LinkedHashMap;
import java.util.Map;
import net.createtraincontrol.lcd.StationSign;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.createtraincontrol.client.ScrollFitScreen;
import net.minecraft.network.chat.Component;

/** Edits the selected printed panel. The designer sends the whole draft through SetLayoutPayload. */
final class StationSignScreen extends ScrollFitScreen {
    private final LcdScreen editor;
    private final JsonObject draft;
    private final Map<String, EditBox> fields = new LinkedHashMap<>();
    private boolean reverse;
    private Component failure;
    private int left, top, column;

    StationSignScreen(LcdScreen editor) {
        super(label("title"));
        this.editor = editor;
        draft = JsonParser.parseString(editor.selectedContent().data()).getAsJsonObject();
        reverse = draft.has("reverse") && draft.get("reverse").isJsonPrimitive() && draft.get("reverse").getAsBoolean();
    }

    static Component label(String key) {
        return Component.translatable("create_train_controlling_systems.lcd.station_sign." + key);
    }

    @Override
    protected int minHeight() {
        return 224;
    }

    @Override
    protected void layout() {
        column = Math.min(144, (width - 74) / 3);
        left = (width - 3 * column - 54) / 2;
        top = (height - 210) / 2;
        fields.clear();
        for (int i = 0; i < StationSign.FIELDS.size(); i++) {
            String key = StationSign.FIELDS.get(i);
            int col = i == 9 ? 1 : i % 3;
            int row = i / 3;
            var value = draft.get(key);
            var box = new EditBox(font, left + 54 + col * column, top + 44 + row * 24,
                    column - 6, 16, Component.empty().append(heading(col)).append(" ").append(rowTitle(row)));
            box.setMaxLength(StationSign.limit(key));
            box.setValue(value != null && value.isJsonPrimitive() ? value.getAsString() : "");
            box.setResponder(text -> draft.addProperty(key, text));
            fields.put(key, addRenderableWidget(box));
        }
        addRenderableWidget(Button.builder(direction(), button -> {
            reverse = !reverse;
            button.setMessage(direction());
        }).bounds(left + 53, top + 145, column, 18).build());
        addRenderableWidget(Button.builder(label("swap"), button -> {
            for (String suffix : new String[]{"", "En", "Number"}) {
                var a = fields.get("left" + suffix);
                var b = fields.get("right" + suffix);
                String text = a.getValue();
                a.setValue(b.getValue());
                b.setValue(text);
            }
        }).bounds(left + 53 + column, top + 145, column, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> onClose())
                .bounds(width / 2 - 105, top + 185, 100, 19).build());
        addRenderableWidget(Button.builder(label("apply"), button -> apply())
                .bounds(width / 2 + 5, top + 185, 100, 19).build());
    }

    private Component direction() {
        return label(reverse ? "west" : "east");
    }

    private static Component heading(int column) {
        return label(StationSign.FIELDS.get(column));
    }

    private static Component rowTitle(int row) {
        return label(switch (row) {
            case 0 -> "name";
            case 1 -> "english";
            case 2 -> "number";
            default -> "kana";
        });
    }

    private void apply() {
        var data = new JsonObject();
        fields.forEach((key, box) -> {
            String value = box.getValue().strip();
            if (!value.isEmpty()) {
                data.addProperty(key, value);
            }
        });
        if (!data.has("here")) {
            failure = label("required");
            return;
        }
        data.addProperty("reverse", reverse);
        failure = editor.setSelectedData(data.toString());
        if (failure == null) {
            onClose();
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(editor);
    }

    @Override
    protected void renderPanel(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int right = width - left;
        g.fill(left - 8, top - 4, right + 8, top + 212, 0xff565c62);
        g.renderOutline(left - 8, top - 4, right - left + 16, 216, 0xffaab1b6);
        g.fill(left - 3, top + 1, right + 3, top + 18, 0xff292e33);
        g.fill(left, top + 4, left + 2, top + 14, 0xffe3b765);
        g.drawString(font, title, left + 7, top + 5, 0xffedf0ed);
        g.fill(left - 3, top + 22, right + 3, top + 139, 0xff292e33);
        g.fill(left + 52 + column, top + 22, left + 52 + 2 * column, top + 139, 0xff35474d);
        for (int i = 0; i < 3; i++) {
            g.drawCenteredString(font, heading(i), left + 51 + i * column + column / 2, top + 28, i == 1 ? 0xff73e6ef : 0xffffff);
        }
        for (int i = 0; i < 4; i++) {
            g.drawString(font, rowTitle(i), left, top + 48 + i * 24, 0xffffff);
        }
        g.drawCenteredString(font, failure == null ? label("hint") : failure, width / 2, top + 170,
                failure == null ? 0xdde5ef : 0xff8877);
    }
}
