package net.createtraincontrol.announce.client;

import net.createtraincontrol.announce.audio.ClientAudio;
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
 * The broadcast console, with a tab for text to speech broadcasts (lines typed with variables) and one for broadcasts
 * put together from recorded parts; each tab lists its broadcasts one at a time. Each says when it plays (approach, arrival, departure,
 * in the train), for which station (a pattern: * and ?), and what: its parts, edited on their own screen.
 * The recorded words the parts can say are edited on another.
 */
public final class BroadcastScreen extends net.createtraincontrol.client.ScrollFitScreen {
    private static final String KEY = Draft.KEY;
    private final Draft draft;
    private final List<Label> labels = new java.util.ArrayList<>();

    private record Label(int x, int y, Component text) { }

    private static final List<BroadcastRule.Kind> SYNTH_KINDS = List.of(BroadcastRule.Kind.APPROACH, BroadcastRule.Kind.PASSING,
        BroadcastRule.Kind.ARRIVAL, BroadcastRule.Kind.DEPARTURE, BroadcastRule.Kind.IDLE, BroadcastRule.Kind.INTERIOR);
    private static final List<BroadcastRule.Kind> RECORDED_KINDS = SYNTH_KINDS;

    public static void open(List<BroadcastRule> rules, List<Word> words, boolean speech, List<String> speakers) {
        Minecraft.getInstance().setScreen(new BroadcastScreen(new Draft(rules, words, speech, speakers)));
    }

    BroadcastScreen(Draft draft) {
        super(Component.translatable(KEY + "title"));
        this.draft = draft;
    }

    private void move(int by) {
        List<Integer> shown = draft.shown();
        if (!shown.isEmpty()) {
            int at = Math.max(0, shown.indexOf(draft.index));
            draft.index = shown.get(Math.floorMod(at + by, shown.size()));
            rebuildWidgets();
        }
    }

    /** The kinds a rule on the shown tab can be: text to speech has approach, departure, idle and in-train. */
    private List<BroadcastRule.Kind> kinds(BroadcastRule.Kind current) {
        List<BroadcastRule.Kind> kinds = new java.util.ArrayList<>(draft.synthTab ? SYNTH_KINDS : RECORDED_KINDS);
        if (!kinds.contains(current)) {
            kinds.add(current);
        }
        return kinds;
    }

    private static BroadcastRule copy(BroadcastRule r, BroadcastRule.Kind kind, String station, String line, String category, int volume,
                                      int range, BroadcastRule.Trigger trigger, int value) {
        return new BroadcastRule(r.id(), kind, station, line, category, r.parts(), volume, range, trigger, value, r.synth());
    }

    @Override
    protected void rebuildWidgets() {
        labels.clear();
        super.rebuildWidgets();
    }

    private int statusY;

    @Override
    protected int minHeight() {
        return 310;
    }

    @Override
    protected void layout() {
        int left = width / 2 - 160;
        Button speechTab = addRenderableWidget(Button.builder(Component.translatable(KEY + "tab.synth"), b -> {
            draft.synthTab = true;
            rebuildWidgets();
        }).bounds(left, 20, 156, 20).build());
        Button recordedTab = addRenderableWidget(Button.builder(Component.translatable(KEY + "tab.recorded"), b -> {
            draft.synthTab = false;
            rebuildWidgets();
        }).bounds(left + 164, 20, 156, 20).build());
        speechTab.active = !draft.synthTab;
        recordedTab.active = draft.synthTab;
        boolean hasRule = draft.hasRule();
        int top = 44;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> move(-1)).bounds(left, top, 20, 20).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> move(1)).bounds(left + 24, top, 20, 20).build());
        addRenderableWidget(Button.builder(Component.translatable(KEY + "add"), b -> {
            if (draft.rules.size() < BroadcastRule.MAX_RULES) {
                draft.rules.add(BroadcastRule.create(BroadcastRule.Kind.APPROACH, draft.synthTab));
                draft.index = draft.rules.size() - 1;
                rebuildWidgets();
            }
        }).bounds(left + 190, top, 60, 20).build());
        Button delete = addRenderableWidget(Button.builder(Component.translatable(KEY + "delete"), b -> {
            draft.rules.remove(draft.index);
            draft.index = Math.max(0, Math.min(draft.index, draft.rules.size() - 1));
            rebuildWidgets();
        }).bounds(left + 254, top, 66, 20).build());
        delete.active = hasRule;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            PacketDistributor.sendToServer(new BroadcastRules.Save(draft.rules, draft.words));
            long ready = draft.rules.stream().filter(r -> r.ready(draft.speech)).count();
            minecraft.player.displayClientMessage(Component.translatable(KEY + "saved", draft.rules.size(), ready), false);
            onClose();
        }).bounds(left, height - 28, 156, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(left + 164, height - 28, 156, 20).build());
        int y = height - 54;
        if (!draft.synthTab) {
            addRenderableWidget(Button.builder(Component.translatable(KEY + "words"), b -> minecraft.setScreen(new WordsScreen(this, draft)))
                .bounds(left, y, 156, 20).build());
        }
        if (!hasRule) {
            return;
        }
        BroadcastRule rule = draft.rule();
        if (draft.synthTab) {
            addRenderableWidget(Button.builder(Component.translatable(KEY + "script", rule.lines().size()),
                b -> minecraft.setScreen(new ScriptScreen(this, draft))).bounds(left + 164, y, 100, 20).build());
        } else {
            addRenderableWidget(Button.builder(Component.translatable(KEY + "parts", rule.parts().size()),
                b -> minecraft.setScreen(new PartsScreen(this, draft))).bounds(left + 164, y, 100, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable(KEY + "preview"),
            b -> PacketDistributor.sendToServer(new BroadcastRules.Preview(draft.rule()))).bounds(left + 268, y, 52, 20)
            .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(KEY + "preview.tooltip"))).build());
        y = top + 24;
        addRenderableWidget(CycleButton.<BroadcastRule.Kind>builder(kind -> Component.translatable(KEY + "kind." + kind.name().toLowerCase()))
            .withValues(kinds(rule.kind())).withInitialValue(rule.kind())
            .create(left, y, 320, 20, Component.translatable(KEY + "kind"), (button, kind) -> {
                // a number or timing of the kind it was would mean something else now
                draft.update(r -> copy(r, kind, r.station(), r.line(), r.category(), r.volume(), r.range(),
                    kind == r.kind() ? r.trigger() : BroadcastRule.Trigger.ARRIVAL, kind == r.kind() ? r.value() : BroadcastRule.defaultValue(kind)));
                rebuildWidgets();
            }));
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
                draft.update(r -> copy(r, r.kind(), r.station(), r.line(), r.category(), percent, r.range(), r.trigger(), r.value()));
            }
        });
        y += 24;
        if (rule.kind().platform) {
            number(left, y, KEY + "range", rule.range(), value -> draft.update(r -> copy(r, r.kind(), r.station(), r.line(),
                r.category(), r.volume(), value, r.trigger(), r.value())));
            y += 24;
        }
        if (rule.kind() == BroadcastRule.Kind.IDLE) {
            number(left, y, KEY + "interval", rule.value(), value -> draft.update(r -> copy(r,
                r.kind(), r.station(), r.line(), r.category(), r.volume(), r.range(), r.trigger(), value)));
        } else if (rule.kind() == BroadcastRule.Kind.INTERIOR) {
            addRenderableWidget(CycleButton.<BroadcastRule.Trigger>builder(trigger -> Component.translatable(KEY + "trigger." + trigger.name().toLowerCase()))
                .withValues(BroadcastRule.Trigger.values()).withInitialValue(rule.trigger())
                .create(left, y, 190, 20, Component.translatable(KEY + "trigger"), (button, trigger) -> {
                    draft.update(r -> copy(r, r.kind(), r.station(), r.line(), r.category(), r.volume(), r.range(), trigger, r.value()));
                    rebuildWidgets();
                }));
            if (rule.trigger().takesValue) {
                EditBox value = new EditBox(font, left + 194, y, 126, 20, Component.empty());
                value.setValue(Integer.toString(rule.value()));
                value.setResponder(text -> parse(text, number -> draft.update(r -> copy(r, r.kind(), r.station(), r.line(),
                    r.category(), r.volume(), r.range(), r.trigger(), number))));
                addRenderableWidget(value);
            }
        }
        statusY = y + 30;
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
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFF);
        int left = width / 2 - 160;
        List<Integer> shown = draft.shown();
        graphics.drawString(font, !draft.hasRule() ? Component.translatable(KEY + "empty")
            : Component.translatable(KEY + "count", shown.indexOf(draft.index) + 1, shown.size(),
                shown.stream().filter(i -> draft.rules.get(i).ready(draft.speech)).count()), left + 50, 50, 0xCCCCCC);
        if (draft.synthTab) {
            graphics.drawWordWrap(font, Component.translatable(KEY + (draft.speech ? "speech_on" : "speech_off_short")), left, height - 48, 156,
                draft.speech ? 0x99CC99 : 0xFF9977);
        }
        for (Label label : labels) {
            graphics.drawString(font, label.text(), label.x(), label.y(), 0xCCCCCC);
        }
        if (draft.hasRule()) {
            BroadcastRule rule = draft.rule();
            String status = rule.ready(draft.speech) ? "ready" : rule.parts().isEmpty() ? (rule.synth() ? "unset_script" : "unset_parts") : "no_speech";
            graphics.fill(left, statusY - 4, left + 320, statusY + 12, 0x80000000);
            graphics.drawCenteredString(font, Component.translatable(KEY + "status." + status), width / 2, statusY,
                status.equals("ready") ? 0x77EE77 : 0xFFAA55);
            if (rule.kind().platform) {
                // where it plays: the platform speakers set to a station, as the server listed them on opening
                Component where = draft.speakers.isEmpty() ? Component.translatable(KEY + "speakers.none")
                    : Component.translatable(KEY + "speakers", draft.speakers.stream().map(BroadcastScreen::speaker)
                        .collect(java.util.stream.Collectors.joining(", ")));
                graphics.drawWordWrap(font, where, left, statusY + 18, 320, draft.speakers.isEmpty() ? 0xFFAA55 : 0xCCCCCC);
            }
            graphics.drawCenteredString(font, Component.translatable(KEY + "hint." + (draft.rule().kind() == BroadcastRule.Kind.IDLE ? "idle"
                    : draft.rule().kind().onTheWay() ? draft.rule().kind().name().toLowerCase(java.util.Locale.ROOT) : draft.rule().kind().platform ? "platform" : "interior")),
                width / 2, height - 68, 0x999999);
        }
    }

    /** "station\tplatform\tcount" from the server, as shown: "Station 1 ×2", "Station (all)", "nearest (1)". */
    private static String speaker(String entry) {
        String[] f = entry.split("\t", -1);
        String platform = f.length > 1 ? f[1] : "";
        String name = f[0].isEmpty() ? Component.translatable("create_train_controlling_systems.speaker.nearest_short", platform).getString()
            : f[0] + " " + (platform.isEmpty() ? Component.translatable("create_train_controlling_systems.speaker.all").getString() : platform);
        return name + (f.length > 2 && !f[2].equals("1") ? " ×" + f[2] : "");
    }

    @Override
    public void onClose() {
        ClientAudio.stopLocal(BroadcastRules.PREVIEW_KEY);
        ClientAudioListener.clear();
        Minecraft.getInstance().setScreen(null);
    }
}
