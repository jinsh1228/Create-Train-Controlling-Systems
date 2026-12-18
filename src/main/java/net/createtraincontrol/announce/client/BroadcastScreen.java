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

    private static final BroadcastRule.Kind[] TABS = {BroadcastRule.Kind.APPROACH, BroadcastRule.Kind.PASSING, BroadcastRule.Kind.ARRIVAL,
        BroadcastRule.Kind.DEPARTURE, BroadcastRule.Kind.IDLE, BroadcastRule.Kind.INTERIOR, BroadcastRule.Kind.INTERIOR_ARRIVING};

    public static void open(List<BroadcastRule> rules, List<Word> words, boolean speech, List<String> speakers) {
        Minecraft.getInstance().setScreen(new BroadcastScreen(new Draft(rules, words, speech, speakers)));
    }

    BroadcastScreen(Draft draft) {
        super(Component.translatable(KEY + "title"));
        this.draft = draft;
    }

    /** A button showing a sound of the rule; it opens the list to choose another. */
    private Button soundButton(int x, int y, boolean before, String id, Consumer<String> set) {
        Component label = Component.translatable(soundKey(draft.rule().kind(), before));
        return Button.builder(label.copy().append(": ").append(Draft.audioLabel(id)),
            b -> minecraft.setScreen(new SoundPickerScreen(this, label, id, set))).bounds(x, y, 320, 20).build();
    }

    private void move(int by) {
        List<Integer> shown = draft.shown();
        if (!shown.isEmpty()) {
            int at = Math.max(0, shown.indexOf(draft.index));
            draft.index = shown.get(Math.floorMod(at + by, shown.size()));
            rebuildWidgets();
        }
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

    private int countY;
    private int statusY;
    private int hintY;
    /** Where the last layout ended: the height it needs. */
    private int laidOut = 310;

    @Override
    protected int minHeight() {
        return laidOut;
    }

    @Override
    protected void layout() {
        int left = width / 2 - 160;
        // One tab a kind; what is shown when the console is put away is what a right-click on a speaker sets there.
        var tabs = TABS;
        int tabWidth = (320 - 3 * (tabs.length - 1)) / tabs.length;
        for (int i = 0; i < tabs.length; i++) {
            var kind = tabs[i];
            Button tab = addRenderableWidget(Button.builder(Component.translatable(KEY + "tab.kind." + kind.name().toLowerCase(java.util.Locale.ROOT)), b -> {
                Draft.kindTab = kind;
                rebuildWidgets();
            }).bounds(left + i * (tabWidth + 3), 20, tabWidth, 20)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(KEY + "kind." + kind.name().toLowerCase(java.util.Locale.ROOT))))
                .build());
            tab.active = Draft.kindTab != kind;
        }
        boolean hasRule = draft.hasRule();
        // Everything flows down from the top, so nothing overlaps however short the window is: what does not fit
        // scrolls (the laid out height is where the flow ends).
        int y = 44;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> move(-1)).bounds(left, y, 20, 20).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> move(1)).bounds(left + 24, y, 20, 20).build());
        for (boolean synth : new boolean[] {true, false}) {
            addRenderableWidget(Button.builder(Component.translatable(KEY + (synth ? "add.synth" : "add.recorded")), b -> {
                if (draft.rules.size() < BroadcastRule.MAX_RULES) {
                    draft.rules.add(BroadcastRule.create(Draft.kindTab, synth));
                    draft.index = draft.rules.size() - 1;
                    rebuildWidgets();
                }
            }).bounds(left + (synth ? 52 : 136), y, 80, 20).build());
        }
        Button delete = addRenderableWidget(Button.builder(Component.translatable(KEY + "delete"), b -> {
            draft.rules.remove(draft.index);
            draft.index = Math.max(0, Math.min(draft.index, draft.rules.size() - 1));
            rebuildWidgets();
        }).bounds(left + 240, y, 80, 20).build());
        delete.active = hasRule;
        y += 24;
        countY = y + 2;
        y += 14;
        if (hasRule) {
            y = settings(left, y, draft.rule());
        }
        statusY = y + 4;
        if (hasRule) {
            y += 20;
            if (draft.rule().kind().platform) {
                y += 4 + lines(where()) * 9 + 4 + lines(Component.translatable(KEY + "assign.hint")) * 9;
            }
        }
        hintY = y + 4;
        y += 4 + lines(kindHint()) * 9 + 6;
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            PacketDistributor.sendToServer(new BroadcastRules.Save(draft.rules, draft.words));
            long ready = draft.rules.stream().filter(r -> r.ready(draft.speech)).count();
            minecraft.player.displayClientMessage(Component.translatable(KEY + "saved", draft.rules.size(), ready), false);
            onClose();
        }).bounds(left, y, 156, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(left + 164, y, 156, 20).build());
        laidOut = y + 28;
    }

    /** The rows of the shown broadcast's settings from {@code y}; returns where they end. */
    private int settings(int left, int y, BroadcastRule rule) {
        BroadcastRule.Kind tab = Draft.tab(rule.kind());
        if (tab == BroadcastRule.Kind.ARRIVAL || tab == BroadcastRule.Kind.APPROACH) {
            // one tab for both: the arrival (approach) broadcast of trains that go on, and of those ending their run here
            BroadcastRule.Kind terminal = tab == BroadcastRule.Kind.ARRIVAL ? BroadcastRule.Kind.TERMINAL_ARRIVAL : BroadcastRule.Kind.TERMINAL_APPROACH;
            addRenderableWidget(CycleButton.<BroadcastRule.Kind>builder(kind -> Component.translatable(KEY + "arrival_for."
                    + kind.name().toLowerCase(java.util.Locale.ROOT)))
                .withValues(tab, terminal).withInitialValue(rule.kind())
                .create(left, y, 320, 20, Component.translatable(KEY + "arrival_for"), (button, kind) -> {
                    draft.update(r -> copy(r, kind, r.station(), r.line(), r.category(), r.volume(), r.range(), r.trigger(), r.value()));
                    rebuildWidgets();
                }));
            y += 24;
        }
        if (rule.synth() && (rule.kind().onTheWay() || rule.kind() == BroadcastRule.Kind.DEPARTURE || rule.kind() == BroadcastRule.Kind.IDLE)) {
            // the sounds of a station broadcast, named for what they are, a row each so a long file name fits: an
            // approach's chime and closing melody, a departure's melody (its lines after the melody are the script), the
            // chime of one of the other (idle) broadcasts
            addRenderableWidget(soundButton(left, y, true, rule.soundBefore(),
                id -> draft.update(r -> r.withScript(String.join("\n", r.lines()), id, r.soundAfter()))));
            y += 24;
            if (rule.kind().onTheWay()) {
                addRenderableWidget(soundButton(left, y, false, rule.soundAfter(),
                    id -> draft.update(r -> r.withScript(String.join("\n", r.lines()), r.soundBefore(), id))));
                y += 24;
            }
        }
        boolean range = rule.kind().platform;
        addRenderableWidget(new AbstractSliderButton(left, y, range ? 196 : 320, 20, Component.empty(), rule.volume() / 100.0) {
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
        if (range) {
            // the range beside the volume: both say how loud and how far
            number(left + 204, y, 116, KEY + "range", rule.range(), value -> draft.update(r -> copy(r, r.kind(), r.station(), r.line(),
                r.category(), r.volume(), value, r.trigger(), r.value())));
        }
        y += 24;
        if (rule.kind() == BroadcastRule.Kind.IDLE) {
            number(left, y, 320, KEY + "interval", rule.value(), value -> draft.update(r -> copy(r,
                r.kind(), r.station(), r.line(), r.category(), r.volume(), r.range(), r.trigger(), value)));
            y += 24;
        }
        // what it says, and listening to it
        Component script = rule.synth()
            ? Component.translatable(KEY + (rule.kind() == BroadcastRule.Kind.DEPARTURE ? "script.departure" : "script"), rule.lines().size())
            : Component.translatable(KEY + "parts", rule.parts().size());
        int scriptWidth = rule.synth() ? 264 : 130;
        addRenderableWidget(Button.builder(script, b -> minecraft.setScreen(rule.synth() ? new ScriptScreen(this, draft) : new PartsScreen(this, draft)))
            .bounds(left, y, scriptWidth, 20).build());
        if (!rule.synth()) {
            addRenderableWidget(Button.builder(Component.translatable(KEY + "words"), b -> minecraft.setScreen(new WordsScreen(this, draft)))
                .bounds(left + 134, y, 130, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable(KEY + "preview"),
            b -> PacketDistributor.sendToServer(new BroadcastRules.Preview(draft.rule()))).bounds(left + 268, y, 52, 20)
            .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(KEY + "preview.tooltip"))).build());
        return y + 24;
    }

    private int lines(Component text) {
        return Math.max(1, font.split(text, 320).size());
    }

    /** Where the shown broadcast plays: the platform speakers set to a station, as the server listed them on opening. */
    private Component where() {
        return draft.speakers.isEmpty() ? Component.translatable(KEY + "speakers.none")
            : Component.translatable(KEY + "speakers", draft.speakers.stream().map(BroadcastScreen::speaker)
                .collect(java.util.stream.Collectors.joining(", ")));
    }

    /** When the broadcasts of the shown tab play. */
    private Component kindHint() {
        BroadcastRule.Kind kind = draft.hasRule() ? draft.rule().kind() : Draft.kindTab;
        String key = kind == BroadcastRule.Kind.IDLE || kind.onTheWay() || kind == BroadcastRule.Kind.TERMINAL_ARRIVAL || !kind.platform
            ? kind.name().toLowerCase(java.util.Locale.ROOT) : "platform";
        return Component.translatable(KEY + "hint." + key);
    }

    /** The name of a text to speech rule's sound before or after its lines, for its kind ("chime", "approach melody"…). */
    static String soundKey(BroadcastRule.Kind kind, boolean before) {
        String which = before ? "sound_before" : "sound_after";
        return switch (kind) {
            case APPROACH, PASSING, DEPARTURE, IDLE -> KEY + which + "." + kind.name().toLowerCase(java.util.Locale.ROOT);
            case TERMINAL_APPROACH -> KEY + which + ".approach";
            default -> KEY + which;
        };
    }

    /** A labelled box {@code width} wide from {@code left}: the label, then the box in the rest. */
    private void field(int left, int y, int width, String key, String initial, Consumer<String> responder) {
        int labelWidth = font.width(Component.translatable(key)) + 6;
        EditBox box = new EditBox(font, left + labelWidth, y, width - labelWidth, 20, Component.translatable(key));
        box.setMaxLength(BroadcastRule.MAX_PATTERN);
        box.setValue(initial);
        box.setResponder(responder);
        addRenderableWidget(box);
        labels.add(new Label(left, y + 6, Component.translatable(key)));
    }

    private void number(int left, int y, int width, String key, int initial, IntConsumer responder) {
        field(left, y, width, key, Integer.toString(initial), text -> parse(text, responder));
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
                shown.stream().filter(i -> draft.rules.get(i).ready(draft.speech)).count()), left, countY, 0xCCCCCC);
        for (Label label : labels) {
            graphics.drawString(font, label.text(), label.x(), label.y(), 0xCCCCCC);
        }
        if (draft.hasRule()) {
            BroadcastRule rule = draft.rule();
            // on the count's line, at the right: how it is made, and whether text to speech works
            int right = left + 320;
            if (rule.synth()) {
                Component speech = Component.translatable(KEY + (draft.speech ? "speech_on" : "speech_off_short"));
                right -= font.width(speech);
                graphics.drawString(font, speech, right, countY, draft.speech ? 0x99CC99 : 0xFF9977);
                right -= 8;
            }
            Component type = Component.translatable(KEY + "type", Component.translatable(KEY + (rule.synth() ? "tab.synth" : "tab.recorded")));
            graphics.drawString(font, type, right - font.width(type), countY, 0xCCCCCC);
            String status = rule.ready(draft.speech) ? "ready" : rule.parts().isEmpty() ? (rule.synth() ? "unset_script" : "unset_parts") : "no_speech";
            graphics.fill(left, statusY - 4, left + 320, statusY + 12, 0x80000000);
            graphics.drawCenteredString(font, Component.translatable(KEY + "status." + status), width / 2, statusY,
                status.equals("ready") ? 0x77EE77 : 0xFFAA55);
            if (rule.kind().platform) {
                Component where = where();
                graphics.drawWordWrap(font, where, left, statusY + 16, 320, draft.speakers.isEmpty() ? 0xFFAA55 : 0xCCCCCC);
                graphics.drawWordWrap(font, Component.translatable(KEY + "assign.hint"), left, statusY + 20 + lines(where) * 9, 320, 0x88BBFF);
            }
        }
        graphics.drawWordWrap(font, kindHint(), left, hintY, 320, 0x999999);
    }

    /** "station\tplatform\tcount" from the server, as shown: "Station 1 ×2", "Station (all)", "nearest (1)". */
    private static String speaker(String entry) {
        String[] f = entry.split("\t", -1);
        String platform = f.length > 1 ? f[1] : "";
        String name = f[0].isEmpty() ? Component.translatable("create_train_controlling_systems.speaker.nearest_short", platform).getString()
            : f[0] + " " + (platform.isEmpty() ? Component.translatable("create_train_controlling_systems.speaker.all").getString() : platform);
        return name + (f.length > 2 && !f[2].equals("1") ? " ×" + f[2] : "");
    }

    /** Not a pause: in single player a paused game holds the preview's sound (and the world) still. */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        // the console remembers the broadcast it was put away on; a right-click on a speaker sets that one there
        PacketDistributor.sendToServer(new BroadcastRules.Select(draft.hasRule() ? java.util.Optional.of(draft.rule().id()) : java.util.Optional.empty()));
        ClientAudio.stopLocal(BroadcastRules.PREVIEW_KEY);
        ClientAudioListener.clear();
        Minecraft.getInstance().setScreen(null);
    }
}
