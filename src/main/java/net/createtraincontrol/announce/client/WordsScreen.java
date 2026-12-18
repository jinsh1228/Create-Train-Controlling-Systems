package net.createtraincontrol.announce.client;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import net.createtraincontrol.announce.audio.ClientAudio;

import net.createtraincontrol.announce.Var;
import net.createtraincontrol.announce.Word;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * The recorded words: for a platform, category, destination, line or station, the file that says its value, such as
 * "快速" or "1番線". A word part of a broadcast plays the recording; where there is none it is read by text to speech.
 */
final class WordsScreen extends net.createtraincontrol.client.ScrollFitScreen {
    private static final String KEY = Draft.KEY;
    private static final int ROWS = 6;
    private final Screen parent;
    private final Draft draft;
    private int page;
    private int rebuildAt = -1;
    private int ticks;

    WordsScreen(Screen parent, Draft draft) {
        super(Component.translatable(KEY + "words_title"));
        this.parent = parent;
        this.draft = draft;
    }

    private void set(int index, Word word) {
        draft.words.set(index, word.clean());
    }

    @Override
    public void tick() {
        ticks++;
        if (rebuildAt >= 0 && ticks >= rebuildAt) {
            rebuildAt = -1;
            rebuildWidgets();
        }
    }

    /** Where the last layout ended: the height it needs. */
    private int laidOut = 236;
    private int hintY;

    @Override
    protected int minHeight() {
        return laidOut;
    }

    @Override
    protected void layout() {
        int left = width / 2 - 170;
        int pages = Math.max(1, (draft.words.size() + ROWS - 1) / ROWS);
        page = Math.min(page, pages - 1);
        int y = 28;
        for (int row = 0; row < ROWS; row++) {
            int index = page * ROWS + row;
            if (index >= draft.words.size()) {
                break;
            }
            Word word = draft.words.get(index);
            int at = index;
            addRenderableWidget(CycleButton.<Var>builder(var -> Component.translatable(KEY + "var." + var.key)).withValues(Var.values())
                .withInitialValue(word.var()).create(left, y, 70, 20, Component.empty(),
                    (button, var) -> set(at, new Word(var, draft.words.get(at).value(), draft.words.get(at).audio()))));
            EditBox value = new EditBox(font, left + 74, y, 100, 20, Component.empty());
            value.setMaxLength(Word.MAX_VALUE);
            value.setValue(word.value());
            value.setResponder(text -> set(at, new Word(draft.words.get(at).var(), text, draft.words.get(at).audio())));
            addRenderableWidget(value);
            addRenderableWidget(Button.builder(Draft.audioLabel(word.audio()),
                b -> minecraft.setScreen(new SoundPickerScreen(this, Component.translatable(KEY + "sounds.title"), word.audio(),
                    picked -> set(at, new Word(draft.words.get(at).var(), draft.words.get(at).value(), picked)))))
                .bounds(left + 178, y, 130, 20).build());
            addRenderableWidget(Button.builder(Component.literal("✕"), b -> {
                draft.words.remove(at);
                rebuildWidgets();
            }).bounds(left + 312, y, 20, 20).build());
            y += 24;
        }
        // under the rows: the page buttons, the hint and Back, one under the other
        int bottom = y + 52;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> {
            page = Math.max(0, page - 1);
            rebuildWidgets();
        }).bounds(left, bottom - 48, 20, 20).build()).active = page > 0;
        addRenderableWidget(Button.builder(Component.literal(">"), b -> {
            page++;
            rebuildWidgets();
        }).bounds(left + 24, bottom - 48, 20, 20).build()).active = page < pages - 1;
        addRenderableWidget(Button.builder(Component.translatable(KEY + "add_word"), b -> {
            if (draft.words.size() < Word.MAX_WORDS) {
                draft.words.add(new Word(Var.CATEGORY, "", ""));
                page = (draft.words.size() - 1) / ROWS;
                rebuildWidgets();
            }
        }).bounds(left + 50, bottom - 48, 100, 20).build());
        hintY = bottom - 22;
        int back = hintY + Math.max(1, font.split(hint(), 320).size()) * 9 + 6;
        addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, b -> onClose()).bounds(width / 2 - 90, back, 180, 20).build());
        laidOut = back + 28;
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.drawCenteredString(font, title, width / 2, 10, 0xFFFFFF);
        int y = hintY;
        for (var line : font.split(hint(), 320)) {
            graphics.drawCenteredString(font, line, width / 2, y, 0x999999);
            y += 9;
        }
    }

    private Component hint() {
        return Component.translatable(KEY + (draft.speech ? "words_hint_speech" : "words_hint_nospeech"));
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
