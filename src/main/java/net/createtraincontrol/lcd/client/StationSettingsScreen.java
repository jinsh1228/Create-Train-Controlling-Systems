package net.createtraincontrol.lcd.client;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.createtraincontrol.lcd.network.StationPayloads;
import net.createtraincontrol.lcd.train.StationTarget;

import java.util.ArrayList;
import java.util.List;

final class StationSettingsScreen extends Screen {
    private static final int ROWS = 4;
    private final LcdScreen editor;
    private final List<Button> rows = new ArrayList<>();
    private List<StationPayloads.Option> options = List.of();
    private StationTarget selected;
    private Component selectedName;
    private StationPayloads.Catalog catalog;
    private String filter = "";
    private int request;
    private int page;
    private long deadline;
    private boolean waiting;
    private Component status;
    private EditBox filterField;
    private String platform = "";
    private boolean byTag;
    private Button namesTab;
    private Button tagsTab;
    private EditBox platformField;
    private Button previous;
    private Button next;
    private Button apply;
    private int left;
    private int top;
    private int panelWidth;

    StationSettingsScreen(LcdScreen editor) {
        super(label("title"));
        this.editor = editor;
        selected = StationTarget.read(editor.selectedContent().data());
        if (selected != null) {
            platform = selected.platform();
            byTag = selected.kind().equals("tag");
            selectedName = selected.kind().equals("tag") ? label("saved_tag") : label("name_option", selected.value());
        }
    }

    static Component label(String key, Object... arguments) {
        return Component.translatable("create_train_controlling_systems.lcd.station." + key, arguments);
    }

    @Override
    protected void init() {
        panelWidth = Math.min(356, width - 12);
        left = (width - panelWidth) / 2;
        top = (height - 236) / 2;
        rows.clear();
        int tabWidth = (panelWidth - 28) / 2;
        namesTab = addRenderableWidget(Button.builder(label("by_name"), button -> selectMode(false))
                .bounds(left + 12, top + 24, tabWidth, 17).build());
        tagsTab = addRenderableWidget(Button.builder(label("by_tag"), button -> selectMode(true))
                .bounds(left + 16 + tabWidth, top + 24, tabWidth, 17).build());
        filterField = new EditBox(font, left + 12, top + 48, panelWidth - 90, 15, label("filter"));
        filterField.setHint(label(byTag ? "tag_filter" : "name_filter"));
        filterField.setMaxLength(StationTarget.MAX_NAME);
        filterField.setValue(filter);
        filterField.setResponder(value -> filter = value);
        addRenderableWidget(filterField);
        addRenderableWidget(Button.builder(label("search"), button -> search())
                .bounds(left + panelWidth - 72, top + 47, 60, 17).build());
        for (int i = 0; i < ROWS; i++) {
            int row = i;
            rows.add(addRenderableWidget(Button.builder(Component.empty(), button -> {
                var option = options.get(page * ROWS + row);
                selected = StationTarget.parse(option.key());
                selectedName = optionName(option);
                updateButtons();
            }).bounds(left + 12, top + 88 + i * 18, panelWidth - 24, 17).build()));
        }
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> changePage(-1))
                .bounds(left + 12, top + 167, 23, 16).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> changePage(1))
                .bounds(left + 37, top + 167, 23, 16).build());
        platformField = new EditBox(font, left + panelWidth - 84, top + 168, 72, 15, label("platform_required"));
        platformField.setMaxLength(StationTarget.MAX_PLATFORM);
        platformField.setFilter(value -> value.codePoints().noneMatch(Character::isISOControl));
        platformField.setValue(platform);
        platformField.setResponder(value -> {
            platform = value;
            updateButtons();
        });
        addRenderableWidget(platformField);
        apply = addRenderableWidget(Button.builder(label("apply"), button -> {
            editor.setStationTarget(selected.withPlatform(platform));
            onClose();
        }).bounds(left + panelWidth - 144, top + 211, 62, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(left + panelWidth - 76, top + 211, 64, 18).build());
        if (request == 0) search();
        else updateButtons();
    }

    private void selectMode(boolean tags) {
        byTag = tags;
        selected = null;
        selectedName = null;
        filterField.setValue("");
        filterField.setHint(label(byTag ? "tag_filter" : "name_filter"));
        platformField.setValue("");
        search();
    }

    private void search() {
        request = StationDataClient.requestCatalog(filter, byTag);
        catalog = null;
        options = List.of();
        page = 0;
        waiting = true;
        deadline = Util.getMillis() + 10_000;
        status = null;
        updateButtons();
    }

    private Component optionName(StationPayloads.Option option) {
        return label(option.key().startsWith("t:") ? "tag_option" : "name_option", option.label());
    }

    private void changePage(int direction) {
        page += direction;
        updateButtons();
    }

    private void updateButtons() {
        for (int i = 0; i < rows.size(); i++) {
            var button = rows.get(i);
            int index = page * ROWS + i;
            button.visible = index < options.size();
            if (!button.visible) continue;
            var option = options.get(index);
            var text = Component.literal(selected != null && selected.withPlatform("").key().equals(option.key()) ? "> " : "")
                    .append(optionName(option));
            button.setMessage(Component.literal(font.plainSubstrByWidth(text.getString(), panelWidth - 36)));
            button.setTooltip(Tooltip.create(optionName(option)));
        }
        previous.active = page > 0;
        next.active = (page + 1) * ROWS < options.size();
        namesTab.active = byTag;
        tagsTab.active = !byTag;
        apply.active = selected != null && (!byTag || !platform.isBlank());
    }

    @Override
    public void tick() {
        var received = StationDataClient.catalog();
        if (received != null && received.request() == request && received != catalog) {
            catalog = received;
            options = received.options();
            page = Math.min(page, Math.max(0, options.size() - 1) / ROWS);
            waiting = false;
            status = received.more() ? label("more") : null;
            if (selected != null) options.stream().filter(option -> option.key().equals(selected.withPlatform("").key())).findFirst()
                    .ifPresent(option -> selectedName = optionName(option));
            updateButtons();
        } else if (waiting && Util.getMillis() >= deadline) {
            waiting = false;
            status = label("timeout");
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(left, top, left + panelWidth, top + 236, 0xff565c62);
        graphics.renderOutline(left, top, panelWidth, 236, 0xffaab1b6);
        graphics.fill(left + 5, top + 5, left + panelWidth - 5, top + 21, 0xff292e33);
        graphics.drawString(font, title, left + 12, top + 9, 0xffedf0ed);
        var target = selectedName == null ? label("choose") : label("selected", selectedName);
        graphics.drawString(font, font.plainSubstrByWidth(target.getString(), panelWidth - 24), left + 12, top + 72, 0xffedf0ed);
        if (options.isEmpty()) graphics.drawCenteredString(font, label(waiting ? "loading" : "empty"), width / 2, top + 109, 0xffc4ccd1);
        graphics.drawString(font, (page + 1) + " / " + (Math.max(0, options.size() - 1) / ROWS + 1), left + 65, top + 171, 0xffedf0ed);
        var platformLabel = label(byTag ? "platform_required" : "platform_optional");
        graphics.drawString(font, platformLabel, left + panelWidth - 90 - font.width(platformLabel), top + 171, 0xffedf0ed);
        if (status != null) {
            graphics.enableScissor(left + 12, top + 190, left + panelWidth - 12, top + 208);
            graphics.drawWordWrap(font, status, left + 12, top + 190, panelWidth - 24, 0xffc4ccd1);
            graphics.disableScissor();
        }
    }

    @Override public void onClose() { minecraft.setScreen(editor); }
    @Override public boolean isPauseScreen() { return false; }
}
