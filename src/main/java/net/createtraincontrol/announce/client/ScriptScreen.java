package net.createtraincontrol.announce.client;

import net.createtraincontrol.announce.BroadcastRule;
import net.createtraincontrol.announce.Part;
import net.createtraincontrol.announce.Var;
import net.createtraincontrol.announce.audio.ClientAudio;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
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
    private Component status = Component.empty();
    private int ticks;
    private int rebuildAt = -1;

    ScriptScreen(Screen parent, Draft draft) {
        super(Component.translatable(KEY + "script_title"));
        this.parent = parent;
        this.draft = draft;
        this.text = String.join("\n", draft.rule().lines());
        this.before = draft.rule().soundBefore();
        this.after = draft.rule().soundAfter();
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
        return 260;
    }

    @Override
    protected void layout() {
        ClientAudioListener.listen(result -> {
            if (result.error().isEmpty()) {
                status = Component.translatable(KEY + "uploaded");
                // the upload fills the first empty sound
                if (before.isEmpty()) {
                    before = result.id();
                } else if (after.isEmpty()) {
                    after = result.id();
                }
            } else {
                status = Component.translatable("create_train_controlling_systems.audio.error." + result.error());
            }
            rebuildAt = ticks + 10;
        });
        int left = width / 2 - 160;
        java.util.List<String> ids = Draft.audioIds();
        addRenderableWidget(CycleButton.<String>builder(Draft::audioLabel).withValues(ids)
            .withInitialValue(ids.contains(before) ? before : "")
            .create(left, 24, 124, 20, Component.translatable(BroadcastScreen.soundKey(draft.rule().kind(), true)), (button, id) -> before = id));
        addRenderableWidget(CycleButton.<String>builder(Draft::audioLabel).withValues(ids)
            .withInitialValue(ids.contains(after) ? after : "")
            .create(left + 128, 24, 124, 20, Component.translatable(BroadcastScreen.soundKey(draft.rule().kind(), false)), (button, id) -> after = id));
        addRenderableWidget(Button.builder(Component.translatable(KEY + "upload"), b -> {
            java.nio.file.Path path = FilePicker.pick();
            if (path != null) {
                status = Component.translatable(KEY + "uploading", path.getFileName().toString());
                ClientAudio.upload(path, path.getFileName().toString());
            }
        }).bounds(left + 256, 24, 64, 20).build());
        int boxHeight = Math.max(48, height - 172);
        box = new MultiLineEditBox(font, left, 48, 320, boxHeight, Component.translatable(KEY + "script_placeholder." + placeholder()),
            Component.translatable(KEY + "script_title"));
        box.setCharacterLimit(BroadcastRule.MAX_PARTS * (Part.MAX_TEXT + 1));
        box.setValue(text);
        box.setValueListener(value -> text = value);
        addRenderableWidget(box);
        int y = 62 + boxHeight;
        int x = left;
        for (Var var : Var.values()) {
            String token = "{" + var.japanese + "}";
            addRenderableWidget(Button.builder(Component.literal(token), b -> insert(token)).bounds(x, y, 50, 20)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(KEY + "var_hint." + var.key))).build());
            x += 54;
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            draft.update(rule -> rule.withScript(text, before, after));
            onClose();
        }).bounds(left, height - 28, 156, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(left + 164, height - 28, 156, 20).build());
        setInitialFocus(box);
    }

    private String placeholder() {
        return switch (draft.rule().kind()) {
            case APPROACH -> "approach";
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
        // an upload's result stands in for the hint until the screen is opened again
        graphics.drawWordWrap(font, status.getString().isEmpty() ? Component.translatable(KEY + "script_hint") : status,
            left, height - 80, 320, status.getString().isEmpty() ? 0xAAAAAA : 0xCCCCCC);
        if (!draft.speech) {
            graphics.drawString(font, Component.translatable(KEY + "speech_off"), left, height - 42, 0xFF9977);
        }
    }

    @Override
    public void onClose() {
        ClientAudioListener.clear();
        minecraft.setScreen(parent);
    }
}
