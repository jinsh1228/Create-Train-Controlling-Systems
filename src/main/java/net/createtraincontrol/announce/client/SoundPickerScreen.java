package net.createtraincontrol.announce.client;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import net.createtraincontrol.announce.audio.AudioClip;
import net.createtraincontrol.announce.audio.ClientAudio;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Picks a sound from a list: the files of the player's broadcast sound folder, or the clips already in the world
 * (other mods' too). Choosing a file of the folder sends it to the world if it is not there yet.
 */
final class SoundPickerScreen extends Screen {
    private static final String KEY = Draft.KEY;
    private final Screen parent;
    private final String current;
    private final Consumer<String> picked;
    private boolean world;
    private boolean sourceKnown;
    private String filter = "";
    private String selectId;
    private List<SoundFolder.LocalSound> local = List.of();
    private SoundList list;
    private Button choose;

    /** {@code picked} gets the id chosen ("" for none); nothing is called when cancelled. */
    SoundPickerScreen(Screen parent, Component title, String current, Consumer<String> picked) {
        super(title);
        this.parent = parent;
        this.current = current;
        this.picked = picked;
        this.selectId = current;
    }

    @Override
    protected void init() {
        ClientAudioListener.listen(result -> {
            if (minecraft.player == null) {
                return;
            }
            if (result.error().isEmpty()) {
                minecraft.player.displayClientMessage(Component.translatable(KEY + "uploaded"), true);
            } else {
                minecraft.player.displayClientMessage(Component.translatable("create_train_controlling_systems.audio.error." + result.error())
                    .withStyle(ChatFormatting.RED), false);
            }
        });
        if (local.isEmpty()) {
            local = SoundFolder.scan();
        }
        if (!sourceKnown) {
            sourceKnown = true;
            world = !current.isEmpty() && local.stream().noneMatch(s -> s.id().equals(current))
                && ClientAudio.clips().stream().anyMatch(c -> c.id().equals(current));
        }
        int left = width / 2 - 160;
        Button folderTab = addRenderableWidget(Button.builder(Component.translatable(KEY + "sounds.folder"), b -> setSource(false))
            .bounds(left, 20, 158, 20).build());
        folderTab.active = world;
        Button worldTab = addRenderableWidget(Button.builder(Component.translatable(KEY + "sounds.world"), b -> setSource(true))
            .bounds(left + 162, 20, 158, 20).build());
        worldTab.active = !world;
        EditBox search = new EditBox(font, left, 44, world ? 320 : 150, 20, Component.translatable(KEY + "sounds.search"));
        search.setHint(Component.translatable(KEY + "sounds.search"));
        search.setValue(filter);
        search.setResponder(text -> {
            filter = text;
            fill();
        });
        addRenderableWidget(search);
        if (!world) {
            addRenderableWidget(Button.builder(Component.translatable(KEY + "sounds.open"), b -> SoundFolder.open())
                .bounds(left + 154, 44, 98, 20).build());
            addRenderableWidget(Button.builder(Component.translatable(KEY + "sounds.rescan"), b -> {
                local = SoundFolder.scan();
                fill();
            }).bounds(left + 256, 44, 64, 20).build());
        }
        list = new SoundList(left, 68, height - 36 - 68);
        addRenderableWidget(list);
        choose = addRenderableWidget(Button.builder(Component.translatable(KEY + "sounds.pick"), b -> choose())
            .bounds(left, height - 28, 100, 20).build());
        Button add = addRenderableWidget(Button.builder(Component.translatable(KEY + "sounds.add"), b -> addFromPc())
            .bounds(left + 104, height - 28, 112, 20).build());
        add.visible = !world;
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(left + 220, height - 28, 100, 20).build());
        fill();
    }

    private void setSource(boolean toWorld) {
        world = toWorld;
        filter = "";
        selectId = current;
        rebuildWidgets();
    }

    /** Fills the list for the source and filter, selecting {@code selectId} if it is there. */
    private void fill() {
        list.clear();
        String needle = filter.toLowerCase(java.util.Locale.ROOT);
        list.add(new Row("", null, Component.translatable(KEY + "no_audio")));
        if (world) {
            for (AudioClip clip : ClientAudio.clips()) {
                if (!clip.name().startsWith("tts: ") && clip.name().toLowerCase(java.util.Locale.ROOT).contains(needle)) {
                    list.add(new Row(clip.id(), null, Component.literal(clip.name() + seconds(clip))));
                }
            }
        } else {
            for (SoundFolder.LocalSound sound : local) {
                if (sound.name().toLowerCase(java.util.Locale.ROOT).contains(needle)) {
                    AudioClip clip = clipOf(sound.id());
                    list.add(new Row(sound.id(), sound, Component.literal(sound.name() + (clip == null ? "" : seconds(clip)) + (clip == null ? "" : "  ✔"))));
                }
            }
        }
        for (Row row : list.children()) {
            if (row.id.equals(selectId)) {
                list.setSelected(row);
                list.center(row);
            }
        }
        choose.active = list.getSelected() != null;
    }

    private static AudioClip clipOf(String id) {
        for (AudioClip clip : ClientAudio.clips()) {
            if (clip.id().equals(id)) {
                return clip;
            }
        }
        return null;
    }

    private static String seconds(AudioClip clip) {
        return clip.seconds() > 0 ? "  (" + Math.round(clip.seconds()) + "s)" : "";
    }

    private void choose() {
        Row row = list.getSelected();
        if (row != null) {
            String id;
            try {
                id = row.local != null ? SoundFolder.use(row.local) : row.id;
            } catch (java.io.IOException e) {
                // an MP3 that does not decode or is too long even at a low rate
                String reason = "size".equals(e.getMessage()) ? "size" : "format";
                minecraft.player.displayClientMessage(Component.translatable("create_train_controlling_systems.audio.error." + reason)
                    .withStyle(net.minecraft.ChatFormatting.RED), false);
                return;
            }
            picked.accept(id);
            minecraft.setScreen(parent);
        }
    }

    private void addFromPc() {
        Path file = FilePicker.pick();
        if (file == null) {
            return;
        }
        try {
            Path copy = SoundFolder.addFromPc(file);
            local = SoundFolder.scan();
            selectId = local.stream().filter(s -> s.path().equals(copy)).map(SoundFolder.LocalSound::id).findFirst().orElse(selectId);
            filter = "";
            rebuildWidgets();
        } catch (IOException e) {
            minecraft.player.displayClientMessage(Component.translatable("create_train_controlling_systems.audio.error.io").withStyle(ChatFormatting.RED), false);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFF);
        if (!world && local.isEmpty()) {
            graphics.drawWordWrap(font, Component.translatable(KEY + "sounds.empty", SoundFolder.folder().toString()),
                width / 2 - 156, 68 + 20, 312, 0xAAAAAA);
        }
    }

    /** Not a pause: in single player a paused game holds the preview's sound (and the world) still. */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    /** One line of the list: the id it stands for, the local file if it is one, and its text. */
    private final class Row extends ObjectSelectionList.Entry<Row> {
        private final String id;
        private final SoundFolder.LocalSound local;
        private final Component text;
        private long clickedAt;

        Row(String id, SoundFolder.LocalSound local, Component text) {
            this.id = id;
            this.local = local;
            this.text = text;
        }

        @Override
        public void render(GuiGraphics graphics, int index, int top, int left, int rowWidth, int rowHeight, int mouseX, int mouseY,
                           boolean hovering, float partialTick) {
            graphics.drawString(font, font.plainSubstrByWidth(text.getString(), rowWidth - 4), left + 2, top + 2, 0xFFFFFF);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            long now = System.currentTimeMillis();
            boolean twice = now - clickedAt < 400;
            clickedAt = now;
            list.setSelected(this);
            choose.active = true;
            selectId = id;
            if (twice) {
                choose();
            }
            return true;
        }

        @Override
        public Component getNarration() {
            return text;
        }
    }

    /** The scrolling list, 12 pixels a row, as wide as the column. */
    private final class SoundList extends ObjectSelectionList<Row> {
        SoundList(int left, int top, int listHeight) {
            super(SoundPickerScreen.this.minecraft, 320, listHeight, top, 12);
            setX(left);
        }

        void add(Row row) {
            addEntry(row);
        }

        void center(Row row) {
            centerScrollOn(row);
        }

        void clear() {
            clearEntries();
        }

        @Override
        public int getRowWidth() {
            return 316;
        }
    }
}
