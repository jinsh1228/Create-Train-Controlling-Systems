package net.createtraincontrol.lcd.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

final class LcdPresetScreen extends net.createtraincontrol.client.ScrollFitScreen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int ROWS = 5;
    private final LcdScreen editor;
    private final LcdPresets storage;
    private final List<LcdPresets.Preset> builtIns;
    private final List<Button> rows = new ArrayList<>();
    private List<LcdPresets.Preset> presets = List.of();
    private String selected;
    private String name = "";
    private boolean builtIn = true;
    private int page;
    private boolean readable;
    private Component status;
    private EditBox nameField;
    private Button previous;
    private Button next;
    private Button save;
    private Button load;
    private Button delete;
    private Button builtInTab;
    private Button savedTab;
    private Button importButton;
    private Button exportButton;
    private boolean choosing;
    private int left;
    private int top;

    LcdPresetScreen(LcdScreen editor, LcdPresets storage) {
        super(label("title"));
        this.editor = editor;
        this.storage = storage;
        builtIns = editor.builtInPresets();
        read();
    }

    static Component label(String key, Object... arguments) {
        return Component.translatable("create_train_controlling_systems.lcd.preset." + key, arguments);
    }

    @Override
    protected int minHeight() {
        return 244;
    }

    @Override
    protected void layout() {
        left = (width - 272) / 2;
        top = (height - 240) / 2;
        rows.clear();
        importButton = addRenderableWidget(Button.builder(label("import"), button -> choose(false))
                .bounds(left + 100, top + 6, 78, 15).build());
        exportButton = addRenderableWidget(Button.builder(label("export"), button -> choose(true))
                .bounds(left + 182, top + 6, 78, 15).build());
        builtInTab = addRenderableWidget(Button.builder(label("built_in"), button -> showBuiltIns(true))
                .bounds(left + 12, top + 25, 120, 16).tooltip(Tooltip.create(label("built_in_hint"))).build());
        savedTab = addRenderableWidget(Button.builder(label("saved_tab"), button -> showBuiltIns(false))
                .bounds(left + 140, top + 25, 120, 16).build());
        for (int i = 0; i < ROWS; i++) {
            int row = i;
            rows.add(addRenderableWidget(Button.builder(Component.empty(), button -> {
                var preset = entries().get(page * ROWS + row);
                selected = preset.name();
                nameField.setValue(presetName(preset).getString());
            }).bounds(left + 12, top + 47 + i * 19, 248, 18).build()));
        }
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> changePage(-1))
                .bounds(left + 12, top + 145, 23, 16).tooltip(Tooltip.create(label("previous"))).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> changePage(1))
                .bounds(left + 37, top + 145, 23, 16).tooltip(Tooltip.create(label("next"))).build());
        load = addRenderableWidget(Button.builder(label("load"), button -> load())
                .bounds(left + 132, top + 145, 62, 16).build());
        delete = addRenderableWidget(Button.builder(label("delete"), button -> delete())
                .bounds(left + 198, top + 145, 62, 16).build());
        nameField = new EditBox(font, left + 12, top + 182, 181, 16, label("name"));
        nameField.setMaxLength(LcdPresets.MAX_NAME);
        nameField.setValue(name);
        nameField.setResponder(value -> {
            name = value;
            status = null;
            updateButtons();
        });
        addRenderableWidget(nameField);
        save = addRenderableWidget(Button.builder(label("save"), button -> save())
                .bounds(left + 198, top + 182, 62, 16).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(left + 198, top + 211, 62, 18).build());
        updateButtons();
    }

    private void read() {
        try {
            presets = storage.list();
            readable = true;
            page = Math.min(page, lastPage());
        } catch (IOException exception) {
            readable = false;
            presets = List.of();
            page = 0;
            fail("read_error", exception);
        }
    }

    private void fail(String key, Throwable exception) {
        LOGGER.warn("Could not manage Train LCD presets", exception);
        status = label(key);
    }

    private List<LcdPresets.Preset> entries() {
        return builtIn ? builtIns : presets;
    }

    private Component presetName(LcdPresets.Preset preset) {
        return builtIn ? label("builtin." + preset.name()) : Component.literal(preset.name());
    }

    private int lastPage() {
        return Math.max(0, entries().size() - 1) / ROWS;
    }

    private void showBuiltIns(boolean value) {
        builtIn = value;
        page = 0;
        selected = null;
        updateButtons();
    }

    private void changePage(int direction) {
        page += direction;
        selected = null;
        updateButtons();
    }

    private void updateButtons() {
        var entries = entries();
        for (int i = 0; i < rows.size(); i++) {
            Button button = rows.get(i);
            int index = page * ROWS + i;
            button.visible = index < entries.size();
            button.active = !choosing;
            if (!button.visible) continue;
            var preset = entries.get(index);
            var presetName = presetName(preset);
            boolean isSelected = preset.name().equals(selected);
            String text = (isSelected ? "> " : "") + presetName.getString();
            if (font.width(text) > 240) text = font.plainSubstrByWidth(text, 234) + "…";
            button.setMessage(Component.literal(text));
            var tooltip = presetName.copy();
            if (builtIn) tooltip.append("\n").append(label("builtin." + preset.name() + ".description"));
            button.setTooltip(Tooltip.create(tooltip));
        }
        builtInTab.active = !choosing && !builtIn;
        savedTab.active = !choosing && builtIn;
        previous.active = !choosing && page > 0;
        next.active = !choosing && page < lastPage();
        save.active = !choosing && readable && !name.isBlank();
        load.active = !choosing && selected != null && (builtIn || readable);
        delete.active = load.active && !builtIn;
        importButton.active = !choosing && readable;
        exportButton.active = !choosing && selected != null;
        nameField.setEditable(!choosing);
    }

    private LcdPresets.Preset selectedPreset() {
        return entries().stream().filter(preset -> preset.name().equals(selected)).findFirst().orElseThrow();
    }

    private void choose(boolean exporting) {
        var preset = exporting ? selectedPreset() : null;
        choosing = true;
        updateButtons();
        String title = label(exporting ? "export" : "import").getString();
        CompletableFuture.supplyAsync(() -> {
            String start = System.getProperty("user.home") + java.io.File.separator;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var filters = stack.mallocPointer(1).put(stack.UTF8("*.json")).flip();
                return exporting ? TinyFileDialogs.tinyfd_saveFileDialog(title, start + "cfs-lcd-preset.json", filters, "JSON")
                        : TinyFileDialogs.tinyfd_openFileDialog(title, start, filters, "JSON", false);
            }
        }).whenComplete((path, error) -> minecraft.execute(() -> {
            choosing = false;
            if (minecraft.screen != this) return;
            if (error != null) {
                fail("file_error", error);
            } else if (path != null) {
                try {
                    if (exporting) {
                        LcdPresets.exportFile(Path.of(path), preset);
                        status = label("exported", Path.of(path).getFileName().toString());
                    } else {
                        importFile(Path.of(path));
                    }
                } catch (IOException | IllegalArgumentException exception) {
                    fail(exporting ? "export_error" : "import_error", exception);
                }
            }
            updateButtons();
        }));
    }

    private void importFile(Path path) throws IOException {
        var imported = LcdPresets.readImport(path);
        long collisions = imported.stream().filter(preset -> presets.stream()
                .anyMatch(existing -> existing.name().equals(preset.name()))).count();
        Runnable action = () -> {
            try {
                storage.importPresets(imported, collisions > 0);
                builtIn = false;
                read();
                if (!readable) return;
                selected = imported.getFirst().name();
                nameField.setValue(selected);
                for (int i = 0; i < presets.size(); i++) {
                    if (presets.get(i).name().equals(selected)) {
                        page = i / ROWS;
                        break;
                    }
                }
                status = label("imported", imported.size());
                updateButtons();
            } catch (IOException exception) {
                fail("import_error", exception);
            }
        };
        if (collisions > 0) confirm("import", label("import_overwrite_prompt", collisions), action);
        else action.run();
    }

    private void save() {
        LcdPresets.Preset preset;
        try {
            preset = editor.snapshot(name);
        } catch (IllegalArgumentException exception) {
            status = label("invalid_name");
            return;
        }
        if (presets.stream().anyMatch(existing -> existing.name().equals(preset.name()))) {
            confirm("overwrite", label("overwrite_prompt", preset.name()), () -> write(preset));
        } else {
            write(preset);
            updateButtons();
        }
    }

    private void write(LcdPresets.Preset preset) {
        try {
            storage.save(preset);
            status = label("saved");
            builtIn = false;
            read();
            if (!readable) return;
            selected = preset.name();
            for (int i = 0; i < presets.size(); i++) {
                if (presets.get(i).name().equals(selected)) {
                    page = i / ROWS;
                    break;
                }
            }
        } catch (IOException exception) {
            fail("save_error", exception);
        }
    }

    private void delete() {
        if (builtIn) return;
        String presetName = selectedPreset().name();
        confirm("delete", label("delete_prompt", presetName), () -> {
            try {
                storage.delete(presetName);
                selected = null;
                status = label("deleted");
                read();
            } catch (IOException exception) {
                fail("delete_error", exception);
            }
        });
    }

    private void load() {
        var selected = selectedPreset();
        var title = presetName(selected);
        var preset = builtIn ? new LcdPresets.Preset(selected.name(), selected.top(), selected.bottom(), selected.panels(),
                editor.snapshot(selected.name()).material()) : selected;
        Component error = editor.presetDataError(preset.panels());
        if (error != null) {
            status = error;
            return;
        }
        if (editor.hasDraftChanges()) {
            minecraft.setScreen(new ConfirmScreen(confirmed -> {
                if (confirmed) apply(preset);
                else minecraft.setScreen(this);
            }, label("load"), label("load_prompt", title)));
        } else {
            apply(preset);
        }
    }

    private void apply(LcdPresets.Preset preset) {
        try {
            editor.loadPreset(preset);
            onClose();
        } catch (IllegalArgumentException exception) {
            fail("invalid_material", exception);
            minecraft.setScreen(this);
        }
    }

    private void confirm(String action, Component prompt, Runnable run) {
        minecraft.setScreen(new ConfirmScreen(confirmed -> {
            if (confirmed) run.run();
            minecraft.setScreen(this);
        }, label(action), prompt));
    }

    @Override
    protected void renderPanel(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left, top, left + 272, top + 240, 0xff565c62);
        graphics.renderOutline(left, top, 272, 240, 0xffaab1b6);
        graphics.fill(left + 5, top + 5, left + 267, top + 21, 0xff292e33);
        graphics.fill(left + 7, top + 8, left + 9, top + 18, 0xffe3b765);
        graphics.drawString(font, title, left + 13, top + 9, 0xffedf0ed);
        if (!builtIn && readable && presets.isEmpty()) graphics.drawCenteredString(font, label("empty"), width / 2, top + 82, 0xffedf0ed);
        graphics.drawString(font, (page + 1) + " / " + (lastPage() + 1), left + 65, top + 149, 0xffedf0ed);
        graphics.drawString(font, label("name"), left + 12, top + 171, 0xffedf0ed);
        if (status != null) graphics.drawWordWrap(font, status, left + 12, top + 204, 178, 0xffedf0ed);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(editor);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
