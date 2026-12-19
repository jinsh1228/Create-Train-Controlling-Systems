package net.createtraincontrol.announce.client;

import net.createtraincontrol.announce.BroadcastRule;
import net.createtraincontrol.announce.Part;
import net.createtraincontrol.announce.Var;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * The lines a text to speech broadcast says, typed in one box: each line is read on its own, with {番線} {種別} {行き先}
 * {路線} {駅} {ドア} (or {platform} … {doors}) replaced by their values. A line with a variable that has no value is left out.
 * The variable buttons type their name where the cursor is. A sound (a chime, a melody) can play before and after the lines.
 */
final class ScriptScreen extends net.createtraincontrol.client.ScrollFitScreen {
    private static final String KEY = Draft.KEY;
    private final Screen parent;
    private final Draft draft;
    private MultiLineEditBox box;
    private String text;
    private String before;
    private String after;

    ScriptScreen(Screen parent, Draft draft) {
        super(Component.translatable(KEY + "script_title"));
        this.parent = parent;
        this.draft = draft;
        this.text = String.join("\n", draft.rule().lines());
        this.before = draft.rule().soundBefore();
        this.after = draft.rule().soundAfter();
    }

    @Override
    protected int minHeight() {
        return 308;
    }

    @Override
    protected void layout() {
        int left = width / 2 - 160;
        // a row each, so a long file name fits
        addRenderableWidget(soundButton(left, 24, true, before, id -> before = id));
        addRenderableWidget(soundButton(left, 48, false, after, id -> after = id));
        int boxHeight = Math.max(48, height - 220);
        box = new MultiLineEditBox(font, left, 72, 320, boxHeight, Component.translatable(KEY + "script_placeholder." + placeholder()),
            Component.translatable(KEY + "script_title"));
        box.setCharacterLimit(BroadcastRule.MAX_PARTS * (Part.MAX_TEXT + 1));
        box.setValue(text);
        box.setValueListener(value -> text = value);
        addRenderableWidget(box);
        int y = 86 + boxHeight;
        int x = left;
        for (Var var : Var.values()) {
            String token = "{" + var.japanese + "}";
            int w = Math.max(50, font.width(token) + 8);
            if (x + w > left + 320) {
                // two rows: the stop variables do not fit beside the others
                x = left;
                y += 24;
            }
            addRenderableWidget(Button.builder(Component.literal(token), b -> insert(token)).bounds(x, y, w, 20)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(KEY + "var_hint." + var.key))).build());
            x += w + 4;
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            draft.update(rule -> rule.withScript(text, before, after));
            onClose();
        }).bounds(left, height - 28, 156, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(left + 164, height - 28, 156, 20).build());
        setInitialFocus(box);
    }

    /** Opens the sound list; this screen is the parent, so coming back re-runs layout with the typed {@code text}. */
    private Button soundButton(int x, int y, boolean isBefore, String id, java.util.function.Consumer<String> set) {
        Component label = Component.translatable(BroadcastScreen.soundKey(draft.rule().kind(), isBefore));
        return Button.builder(label.copy().append(": ").append(Draft.audioLabel(id)),
            b -> minecraft.setScreen(new SoundPickerScreen(this, label, id, picked -> {
                set.accept(picked);
            }))).bounds(x, y, 320, 20).build();
    }

    private String placeholder() {
        return switch (draft.rule().kind()) {
            case APPROACH, TERMINAL_APPROACH -> "approach";
            case PASSING -> "passing";
            case ARRIVAL, TERMINAL_ARRIVAL -> "arrival";
            case DEPARTURE -> "departure";
            case IDLE -> "idle";
            case INTERIOR -> "interior";
            case INTERIOR_ARRIVING -> "interior_arriving";
        };
    }

    /** Types {@code token} at the box's cursor. */
    private void insert(String token) {
        setFocused(box);
        for (char c : token.toCharArray()) {
            box.charTyped(c, 0);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFF);
        int left = width / 2 - 160;
        graphics.drawWordWrap(font, Component.translatable(KEY + "script_hint"), left, height - 80, 320, 0xAAAAAA);
        if (!draft.speech) {
            graphics.drawString(font, Component.translatable(KEY + "speech_off"), left, height - 42, 0xFF9977);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
