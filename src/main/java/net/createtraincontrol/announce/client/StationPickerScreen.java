package net.createtraincontrol.announce.client;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Picks a platform speaker's station from a scrolling list that a search box narrows, however many stations there are. */
final class StationPickerScreen extends Screen {
    private static final String KEY = "create_train_controlling_systems.speaker.";
    private final Screen parent;
    /** The choices: "" (the nearest station) first, then the stations sorted by name. */
    private final List<String> stations;
    private final Consumer<String> picked;
    private String filter = "";
    private String selected;
    private Rows list;
    private Button choose;

    /** {@code picked} gets the station chosen ("" for the nearest); nothing is called when cancelled. */
    StationPickerScreen(Screen parent, List<String> stations, String current, Consumer<String> picked) {
        super(Component.translatable(KEY + "pick"));
        this.parent = parent;
        this.stations = stations.stream().distinct().sorted((a, b) -> a.isEmpty() ? -1 : b.isEmpty() ? 1 : a.compareTo(b)).toList();
        this.selected = current;
        this.picked = picked;
    }

    @Override
    protected void init() {
        int left = width / 2 - 160;
        EditBox search = new EditBox(font, left, 24, 320, 20, Component.translatable(KEY + "pick.search"));
        search.setValue(filter);
        search.setResponder(text -> {
            filter = text;
            fill();
        });
        addRenderableWidget(search);
        setInitialFocus(search);
        list = addRenderableWidget(new Rows(left, 48, height - 48 - 34));
        choose = addRenderableWidget(Button.builder(Component.translatable(KEY + "pick.choose"), b -> choose())
            .bounds(width / 2 - 104, height - 28, 100, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(width / 2 + 4, height - 28, 100, 20).build());
        fill();
    }

    /** Lists the stations whose name holds the search text (any case), keeping the selected one selected. */
    private void fill() {
        list.clear();
        String needle = filter.strip().toLowerCase(Locale.ROOT);
        for (String station : stations) {
            if (station.isEmpty() ? needle.isEmpty() : station.toLowerCase(Locale.ROOT).contains(needle)) {
                Row row = new Row(station);
                list.add(row);
                if (station.equals(selected)) {
                    list.setSelected(row);
                    list.center(row);
                }
            }
        }
        choose.active = list.getSelected() != null;
    }

    private void choose() {
        Row row = list.getSelected();
        if (row != null) {
            picked.accept(row.station);
            minecraft.setScreen(parent);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFF);
        if (filter.isEmpty()) {
            // the box's own hint hides while it has the focus, which it has from the start
            graphics.drawString(font, Component.translatable(KEY + "pick.search"), width / 2 - 156, 30, 0x808080);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    /** One station of the list; a double click chooses it. */
    private final class Row extends ObjectSelectionList.Entry<Row> {
        private final String station;
        private final Component text;
        private long clickedAt;

        Row(String station) {
            this.station = station;
            this.text = station.isEmpty() ? Component.translatable(KEY + "nearest") : Component.literal(station);
        }

        @Override
        public void render(GuiGraphics graphics, int index, int top, int left, int rowWidth, int rowHeight, int mouseX, int mouseY,
                           boolean hovering, float partialTick) {
            graphics.drawString(font, font.plainSubstrByWidth(text.getString(), rowWidth - 4), left + 2, top + 2,
                station.isEmpty() ? 0xFFAA55 : 0xFFFFFF);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            long now = System.currentTimeMillis();
            boolean twice = now - clickedAt < 400;
            clickedAt = now;
            list.setSelected(this);
            selected = station;
            choose.active = true;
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

    /** The scrolling list, 12 pixels a row. */
    private final class Rows extends ObjectSelectionList<Row> {
        Rows(int left, int top, int listHeight) {
            super(StationPickerScreen.this.minecraft, 320, listHeight, top, 12);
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
