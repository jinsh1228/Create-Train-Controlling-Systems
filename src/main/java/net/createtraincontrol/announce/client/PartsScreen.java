package net.createtraincontrol.announce.client;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import net.createtraincontrol.announce.BroadcastRule;
import net.createtraincontrol.announce.Part;
import net.createtraincontrol.announce.Var;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.createtraincontrol.announce.audio.ClientAudio;

/**
 * The parts of one broadcast, in the order they are played: a sound file (a chime, a melody, a recorded phrase),
 * a word of the dictionary (the platform, category or destination), a text read by text to speech, or a pause.
 */
final class PartsScreen extends net.createtraincontrol.client.ScrollFitScreen {
    private static final String KEY = Draft.KEY;
    private static final int ROWS = 5;
    private final Screen parent;
    private final Draft draft;
    private int page;
    private int rebuildAt = -1;
    private int ticks;
    private Component status = Component.empty();

    PartsScreen(Screen parent, Draft draft) {
        super(Component.translatable(KEY + "parts_title"));
        this.parent = parent;
        this.draft = draft;
    }

    private List<Part> parts() {
        return draft.rule().parts();
    }

    private void edit(java.util.function.Consumer<List<Part>> change) {
        List<Part> parts = new ArrayList<>(parts());
        change.accept(parts);
        draft.update(rule -> Draft.withParts(rule, parts));
        rebuildWidgets();
    }

    @Override
    public void tick() {
        ticks++;
        if (rebuildAt >= 0 && ticks >= rebuildAt) {
            rebuildAt = -1;
            rebuildWidgets();
        }
    }

    @Override
    protected int minHeight() {
        return 236;
    }

    @Override
    protected void layout() {
        ClientAudioListener.listen(result -> {
            if (result.error().isEmpty()) {
                status = Component.translatable(KEY + "uploaded");
                int empty = -1;
                for (int i = 0; i < parts().size() && empty < 0; i++) {
                    if (parts().get(i).type() == Part.Type.FILE && parts().get(i).audio().isEmpty()) {
                        empty = i;
                    }
                }
                if (empty >= 0) {
                    draft.setPart(empty, part -> Part.file(result.id()));
                }
            } else {
                status = Component.translatable("create_train_controlling_systems.audio.error." + result.error());
            }
            rebuildAt = ticks + 10;
        });
        int left = width / 2 - 170;
        List<Part> parts = parts();
        int pages = Math.max(1, (parts.size() + ROWS - 1) / ROWS);
        page = Math.min(page, pages - 1);
        int y = 28;
        for (int row = 0; row < ROWS; row++) {
            int index = page * ROWS + row;
            if (index >= parts.size()) {
                break;
            }
            Part part = parts.get(index);
            int at = index;
            addRenderableWidget(Button.builder(Component.literal("↑"), b -> swap(at, at - 1)).bounds(left, y, 14, 20).build()).active = index > 0;
            addRenderableWidget(Button.builder(Component.literal("↓"), b -> swap(at, at + 1)).bounds(left + 15, y, 14, 20).build()).active = index < parts.size() - 1;
            addRenderableWidget(CycleButton.<Part.Type>builder(type -> Component.translatable(KEY + "part." + type.name().toLowerCase()))
                .withValues(Part.Type.values()).withInitialValue(part.type())
                .create(left + 32, y, 70, 20, Component.empty(), (button, type) -> {
                    draft.setPart(at, p -> new Part(type, type == Part.Type.WORD ? Var.PLATFORM.key : "", "", type == Part.Type.PAUSE ? 500 : 0));
                    rebuildWidgets();
                }));
            int content = left + 106;
            switch (part.type()) {
                case FILE -> {
                    List<String> ids = Draft.audioIds();
                    addRenderableWidget(CycleButton.<String>builder(Draft::audioLabel).withValues(ids)
                        .withInitialValue(ids.contains(part.audio()) ? part.audio() : "")
                        .create(content, y, 200, 20, Component.empty(), (button, id) -> draft.setPart(at, p -> Part.file(id))));
                }
                case WORD -> addRenderableWidget(CycleButton.<Var>builder(var -> Component.translatable(KEY + "var." + var.key))
                    .withValues(Var.values()).withInitialValue(part.var())
                    .create(content, y, 200, 20, Component.empty(), (button, var) -> draft.setPart(at, p -> Part.word(var))));
                case TEXT -> {
                    EditBox box = new EditBox(font, content, y, 200, 20, Component.empty());
                    box.setMaxLength(Part.MAX_TEXT);
                    box.setValue(part.text());
                    box.setResponder(text -> draft.setPart(at, p -> Part.text(text)));
                    addRenderableWidget(box);
                }
                case PAUSE -> {
                    EditBox box = new EditBox(font, content, y, 200, 20, Component.empty());
                    box.setValue(Integer.toString(part.value()));
                    box.setResponder(text -> BroadcastScreen.parse(text, millis -> draft.setPart(at, p -> Part.pause(millis))));
                    addRenderableWidget(box);
                }
            }
            addRenderableWidget(Button.builder(Component.literal("✕"), b -> edit(list -> list.remove(at))).bounds(left + 310, y, 20, 20).build());
            y += 24;
        }
        int bottom = height - 28;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> {
            page = Math.max(0, page - 1);
            rebuildWidgets();
        }).bounds(left, bottom - 48, 20, 20).build()).active = page > 0;
        addRenderableWidget(Button.builder(Component.literal(">"), b -> {
            page++;
            rebuildWidgets();
        }).bounds(left + 24, bottom - 48, 20, 20).build()).active = page < pages - 1;
        addRenderableWidget(Button.builder(Component.translatable(KEY + "add_part"), b -> {
            if (parts().size() < BroadcastRule.MAX_PARTS) {
                page = parts().size() / ROWS;
                edit(list -> list.add(Part.file("")));
            }
        }).bounds(left + 50, bottom - 48, 100, 20).build());
        addRenderableWidget(Button.builder(Component.translatable(KEY + "upload"), b -> {
            Path path = FilePicker.pick();
            if (path != null) {
                status = Component.translatable(KEY + "uploading", path.getFileName().toString());
                ClientAudio.upload(path, path.getFileName().toString());
            }
        }).bounds(left + 154, bottom - 48, 100, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, b -> onClose()).bounds(left + 80, bottom, 180, 20).build());
    }

    private void swap(int a, int b) {
        edit(list -> java.util.Collections.swap(list, a, b));
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.drawCenteredString(font, title, width / 2, 10, 0xFFFFFF);
        graphics.drawCenteredString(font, status, width / 2, height - 78, 0xFFFF55);
        graphics.drawCenteredString(font, Component.translatable(KEY + "variables"), width / 2, height - 66, 0x999999);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
