package net.createtraincontrol.announce.client;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import net.createtraincontrol.announce.BroadcastRule;
import net.createtraincontrol.announce.BroadcastRules;
import net.createtraincontrol.announce.Word;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The broadcast console: the list of broadcasts, one at a time. Each says when it plays (approach, arrival, departure,
 * in the train), for which station, line and category (patterns: * and ?), and what: its parts, edited on their own screen.
 * The recorded words the parts can say are edited on another.
 */
public final class BroadcastScreen extends Screen {
    private static final String KEY = Draft.KEY;
    private final Draft draft;
    private final List<Label> labels = new java.util.ArrayList<>();

    private record Label(int x, int y, Component text) { }

    public static void open(List<BroadcastRule> rules, List<Word> words, boolean speech) {
        Minecraft.getInstance().setScreen(new BroadcastScreen(new Draft(rules, words, speech)));
    }

    BroadcastScreen(Draft draft) {
        super(Component.translatable(KEY + "title"));
        this.draft = draft;
    }

    private void move(int by) {
        if (!draft.rules.isEmpty()) {
            draft.index = Math.floorMod(draft.index + by, draft.rules.size());
            rebuildWidgets();
        }
    }

    @Override
    protected void rebuildWidgets() {
        labels.clear();
        super.rebuildWidgets();
    }

    @Override
    protected void init() {
        int left = width / 2 - 160;
        int top = 24;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> move(-1)).bounds(left, top, 20, 20).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> move(1)).bounds(left + 24, top, 20, 20).build());
        addRenderableWidget(Button.builder(Component.translatable(KEY + "add"), b -> {
            if (draft.rules.size() < BroadcastRule.MAX_RULES) {
                draft.rules.add(BroadcastRule.create(BroadcastRule.Kind.APPROACH));
                draft.index = draft.rules.size() - 1;
                rebuildWidgets();
            }
        }).bounds(left + 190, top, 60, 20).build());
        Button delete = addRenderableWidget(Button.builder(Component.translatable(KEY + "delete"), b -> {
            draft.rules.remove(draft.index);
            draft.index = Math.max(0, Math.min(draft.index, draft.rules.size() - 1));
            rebuildWidgets();
        }).bounds(left + 254, top, 66, 20).build());
        delete.active = !draft.rules.isEmpty();
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            PacketDistributor.sendToServer(new BroadcastRules.Save(draft.rules, draft.words));
            onClose();
        }).bounds(left, height - 28, 156, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(left + 164, height - 28, 156, 20).build());
        int y = height - 54;
        addRenderableWidget(Button.builder(Component.translatable(KEY + "words"), b -> minecraft.setScreen(new WordsScreen(this, draft)))
            .bounds(left, y, 156, 20).build());
        if (draft.rules.isEmpty()) {
            return;
        }
        BroadcastRule rule = draft.rule();
        addRenderableWidget(Button.builder(Component.translatable(KEY + "parts", rule.parts().size()),
            b -> minecraft.setScreen(new PartsScreen(this, draft))).bounds(left + 164, y, 156, 20).build());
        y = top + 28;
        addRenderableWidget(CycleButton.<BroadcastRule.Kind>builder(kind -> Component.translatable(KEY + "kind." + kind.name().toLowerCase()))
            .withValues(BroadcastRule.Kind.values()).withInitialValue(rule.kind())
            .create(left, y, 320, 20, Component.translatable(KEY + "kind"), (button, kind) -> {
                draft.update(r -> new BroadcastRule(r.id(), kind, r.station(), r.line(), r.category(), r.parts(), r.volume(), r.range(),
                    r.trigger(), r.value()));
                rebuildWidgets();
            }));
        y += 24;
        field(left, y, KEY + "station", rule.station(), text -> draft.update(r -> new BroadcastRule(r.id(), r.kind(), text, r.line(), r.category(),
            r.parts(), r.volume(), r.range(), r.trigger(), r.value())));
        y += 24;
        field(left, y, KEY + "line", rule.line(), text -> draft.update(r -> new BroadcastRule(r.id(), r.kind(), r.station(), text, r.category(),
            r.parts(), r.volume(), r.range(), r.trigger(), r.value())));
        y += 24;
        field(left, y, KEY + "category", rule.category(), text -> draft.update(r -> new BroadcastRule(r.id(), r.kind(), r.station(), r.line(), text,
            r.parts(), r.volume(), r.range(), r.trigger(), r.value())));
        y += 24;
        addRenderableWidget(new AbstractSliderButton(left, y, 320, 20, Component.empty(), rule.volume() / 100.0) {
            {
                updateMessage();
            }

            @Override
            protected void updateMessage() {
                setMessage(Component.translatable(KEY + "volume", (int) Math.round(value * 100)));
            }

            @Override
            protected void applyValue() {
                int percent = (int) Math.round(value * 100);
                draft.update(r -> new BroadcastRule(r.id(), r.kind(), r.station(), r.line(), r.category(), r.parts(), percent, r.range(),
                    r.trigger(), r.value()));
            }
        });
        y += 24;
        if (rule.kind().platform) {
            number(left, y, KEY + "range", rule.range(), value -> draft.update(r -> new BroadcastRule(r.id(), r.kind(), r.station(), r.line(),
                r.category(), r.parts(), r.volume(), value, r.trigger(), r.value())));
            y += 24;
        }
        if (rule.kind().approach()) {
            number(left, y, KEY + "seconds_before", rule.value(), value -> draft.update(r -> new BroadcastRule(r.id(), r.kind(), r.station(),
                r.line(), r.category(), r.parts(), r.volume(), r.range(), r.trigger(), value)));
        } else if (rule.kind() == BroadcastRule.Kind.INTERIOR) {
            addRenderableWidget(CycleButton.<BroadcastRule.Trigger>builder(trigger -> Component.translatable(KEY + "trigger." + trigger.name().toLowerCase()))
                .withValues(BroadcastRule.Trigger.values()).withInitialValue(rule.trigger())
                .create(left, y, 190, 20, Component.translatable(KEY + "trigger"), (button, trigger) -> {
                    draft.update(r -> new BroadcastRule(r.id(), r.kind(), r.station(), r.line(), r.category(), r.parts(), r.volume(),
                        r.range(), trigger, r.value()));
                    rebuildWidgets();
                }));
            if (rule.trigger().takesValue) {
                EditBox value = new EditBox(font, left + 194, y, 126, 20, Component.empty());
                value.setValue(Integer.toString(rule.value()));
                value.setResponder(text -> parse(text, number -> draft.update(r -> new BroadcastRule(r.id(), r.kind(), r.station(), r.line(),
                    r.category(), r.parts(), r.volume(), r.range(), r.trigger(), number))));
                addRenderableWidget(value);
            }
        }
    }

    private void field(int left, int y, String key, String initial, Consumer<String> responder) {
        EditBox box = new EditBox(font, left + 110, y, 210, 20, Component.translatable(key));
        box.setMaxLength(BroadcastRule.MAX_PATTERN);
        box.setValue(initial);
        box.setResponder(responder);
        addRenderableWidget(box);
        labels.add(new Label(left, y + 6, Component.translatable(key)));
    }

    private void number(int left, int y, String key, int initial, IntConsumer responder) {
        field(left, y, key, Integer.toString(initial), text -> parse(text, responder));
    }

    static void parse(String text, IntConsumer then) {
        try {
            then.accept(Integer.parseInt(text.strip()));
        } catch (NumberFormatException ignored) {
            // keeps the last good number while the box is being typed in
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFF);
        int left = width / 2 - 160;
        graphics.drawString(font, draft.rules.isEmpty() ? Component.translatable(KEY + "empty")
            : Component.literal((draft.index + 1) + " / " + draft.rules.size()), left + 50, 30, 0xCCCCCC);
        for (Label label : labels) {
            graphics.drawString(font, label.text(), label.x(), label.y(), 0xCCCCCC);
        }
        if (!draft.rules.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable(KEY + "hint." + (draft.rule().kind().platform ? "platform" : "interior")),
                width / 2, height - 68, 0x999999);
        }
    }

    @Override
    public void onClose() {
        ClientAudioListener.clear();
        Minecraft.getInstance().setScreen(null);
    }
}
