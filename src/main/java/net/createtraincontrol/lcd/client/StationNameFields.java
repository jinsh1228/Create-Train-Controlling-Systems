package net.createtraincontrol.lcd.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import net.createtraincontrol.lcd.network.StationPayloads;
import net.createtraincontrol.lcd.train.StationNames;

import java.util.Arrays;
import java.util.function.Consumer;

/** The kanji, hiragana and English fields that CFS adds above Create's station screen. */
public final class StationNameFields {
    public static final int HEIGHT = 48;
    private static final String[] KEYS = {"kanji", "kana", "en"};
    private static final int ROW = 14;
    /** The screen waiting for the server's answer. */
    private static StationNameFields open;
    private final BlockPos pos;
    private final EditBox[] boxes = new EditBox[KEYS.length];
    /** What the server holds; null until it has answered, and nothing is sent back before that. */
    private String[] loaded;

    public StationNameFields(BlockPos pos) {
        this.pos = pos;
        open = this;
        PacketDistributor.sendToServer(new StationPayloads.NamesRequest(pos));
    }

    /** Create's screen rebuilds its widgets in every {@code init()}, also on a resize; typed text is carried over. */
    public void init(Font font, int left, int top, int width, Consumer<EditBox> widgets, Consumer<Renderable> drawings) {
        Component[] labels = new Component[KEYS.length];
        int labelWidth = 0;
        for (int i = 0; i < KEYS.length; i++) {
            labels[i] = Component.translatable("create_train_controlling_systems.lcd.station_names." + KEYS[i]);
            labelWidth = Math.max(labelWidth, font.width(labels[i]));
        }
        drawings.accept((graphics, mouseX, mouseY, partialTick) -> {
            graphics.fill(left, top, left + width, top + HEIGHT, 0xC0101018);
            for (int i = 0; i < KEYS.length; i++) {
                graphics.drawString(font, labels[i], left + 6, top + 6 + i * ROW, 0xFFFFFF);
            }
        });
        int x = left + 6 + labelWidth + 5;
        for (int i = 0; i < KEYS.length; i++) {
            EditBox box = new EditBox(font, x, top + 4 + i * ROW, left + width - 5 - x, 12, labels[i]);
            box.setMaxLength(StationNames.MAX_LENGTH);
            box.setValue(boxes[i] == null ? "" : boxes[i].getValue());
            box.setEditable(loaded != null);
            boxes[i] = box;
            widgets.accept(box);
        }
    }

    public static void receive(StationPayloads.Names payload) {
        StationNameFields fields = open;
        if (fields == null || fields.loaded != null || !fields.pos.equals(payload.pos())) {
            return;
        }
        fields.loaded = new String[] {payload.kanji(), payload.kana(), payload.en()};
        for (int i = 0; i < KEYS.length; i++) {
            fields.boxes[i].setValue(fields.loaded[i]);
            fields.boxes[i].setEditable(true);
        }
    }

    /**
     * Sent after Create's own packet, so that the spellings land on the name the player just gave the station. An
     * untouched screen says so; the server then keeps the spellings that name already has.
     */
    public void save() {
        if (open == this) {
            open = null;
        }
        if (loaded == null) {
            return;
        }
        String[] typed = Arrays.stream(boxes).map(box -> box.getValue().strip()).toArray(String[]::new);
        PacketDistributor.sendToServer(new StationPayloads.SetNames(pos, typed[0], typed[1], typed[2], !Arrays.equals(typed, loaded)));
        loaded = typed;
    }
}
