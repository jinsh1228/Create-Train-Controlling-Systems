package net.createtraincontrol.announce.client;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import org.haruyq.createmediasystems.api.AudioClip;
import org.haruyq.createmediasystems.api.ClientAudio;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import net.createtraincontrol.announce.BroadcastRule;
import net.createtraincontrol.announce.BroadcastRules;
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
 * The broadcast console: the list of rules, one at a time. Each says what to play (a file in the world, uploaded here
 * or already there), where (a station, a line and category: patterns with * and ?) and, for approaches and
 * in-train announcements, when.
 */
public final class BroadcastScreen extends Screen {
    private static final String KEY = "create_train_controlling_systems.broadcast.";
    private final List<BroadcastRule> rules;
    private int index;
    private Component status = Component.empty();

    public BroadcastScreen(List<BroadcastRule> rules) {
        super(Component.translatable(KEY + "title"));
        this.rules = new ArrayList<>(rules);
    }

    private BroadcastRule current() {
        return rules.get(index);
    }

    private void update(UnaryOperator<BroadcastRule> change) {
        if (!rules.isEmpty()) {
            rules.set(index, change.apply(current()));
        }
    }

    private static BroadcastRule with(BroadcastRule r, BroadcastRule.Kind kind, String station, String line, String category,
                                      String audio, int volume, int range, BroadcastRule.Trigger trigger, int value) {
        return new BroadcastRule(r.id(), kind, station, line, category, audio, volume, range, trigger, value);
    }

    @Override
    protected void init() {
        ClientAudio.onUploaded(result -> {
            if (result.error().isEmpty()) {
                status = Component.translatable(KEY + "uploaded");
                update(r -> with(r, r.kind(), r.station(), r.line(), r.category(), result.id(), r.volume(), r.range(), r.trigger(), r.value()));
            } else {
                status = Component.translatable("create_media_systems.audio.error." + result.error());
            }
            rebuildWidgets();
        });
        int left = width / 2 - 160;
        int top = 24;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> move(-1)).bounds(left, top, 20, 20).build());
        addRenderableWidget(Button.builder(Component.literal(">"), b -> move(1)).bounds(left + 24, top, 20, 20).build());
        addRenderableWidget(Button.builder(Component.translatable(KEY + "add"), b -> {
            if (rules.size() < BroadcastRule.MAX_RULES) {
                rules.add(BroadcastRule.create(BroadcastRule.Kind.APPROACH_MELODY));
                index = rules.size() - 1;
                rebuildWidgets();
            }
        }).bounds(left + 190, top, 60, 20).build());
        Button delete = addRenderableWidget(Button.builder(Component.translatable(KEY + "delete"), b -> {
            rules.remove(index);
            index = Math.max(0, Math.min(index, rules.size() - 1));
            rebuildWidgets();
        }).bounds(left + 254, top, 66, 20).build());
        delete.active = !rules.isEmpty();
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            PacketDistributor.sendToServer(new BroadcastRules.Save(rules));
            onClose();
        }).bounds(left, height - 28, 156, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(left + 164, height - 28, 156, 20).build());
        if (rules.isEmpty()) {
            return;
        }
        BroadcastRule rule = current();
        int y = top + 28;
        addRenderableWidget(CycleButton.<BroadcastRule.Kind>builder(kind -> Component.translatable(KEY + "kind." + kind.name().toLowerCase()))
            .withValues(BroadcastRule.Kind.values()).withInitialValue(rule.kind())
            .create(left, y, 320, 20, Component.translatable(KEY + "kind"), (button, kind) -> {
                update(r -> with(r, kind, r.station(), r.line(), r.category(), r.audio(), r.volume(), r.range(), r.trigger(), r.value()));
                rebuildWidgets();
            }));
        y += 24;
        field(left, y, KEY + "station", rule.station(), text -> update(r -> with(r, r.kind(), text, r.line(), r.category(), r.audio(), r.volume(), r.range(), r.trigger(), r.value())));
        y += 24;
        field(left, y, KEY + "line", rule.line(), text -> update(r -> with(r, r.kind(), r.station(), text, r.category(), r.audio(), r.volume(), r.range(), r.trigger(), r.value())));
        y += 24;
        field(left, y, KEY + "category", rule.category(), text -> update(r -> with(r, r.kind(), r.station(), r.line(), text, r.audio(), r.volume(), r.range(), r.trigger(), r.value())));
        y += 24;
        List<String> ids = new ArrayList<>();
        ids.add("");
        ClientAudio.clips().forEach(clip -> ids.add(clip.id()));
        addRenderableWidget(CycleButton.<String>builder(id -> id.isEmpty() ? Component.translatable(KEY + "no_audio") : Component.literal(label(id)))
            .withValues(ids).withInitialValue(ids.contains(rule.audio()) ? rule.audio() : "")
            .create(left, y, 190, 20, Component.translatable(KEY + "audio"),
                (button, id) -> update(r -> with(r, r.kind(), r.station(), r.line(), r.category(), id, r.volume(), r.range(), r.trigger(), r.value()))));
        addRenderableWidget(Button.builder(Component.translatable(KEY + "upload"), b -> upload()).bounds(left + 194, y, 76, 20).build());
        Button remove = addRenderableWidget(Button.builder(Component.translatable(KEY + "remove_file"), b -> {
            ClientAudio.delete(current().audio());
            status = Component.translatable(KEY + "removed");
        }).bounds(left + 274, y, 46, 20).build());
        remove.active = !rule.audio().isEmpty();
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
                update(r -> with(r, r.kind(), r.station(), r.line(), r.category(), r.audio(), percent, r.range(), r.trigger(), r.value()));
            }
        });
        y += 24;
        if (rule.kind().platform) {
            field(left, y, KEY + "range", Integer.toString(rule.range()), text -> number(text, value -> update(r -> with(r, r.kind(), r.station(), r.line(),
                r.category(), r.audio(), r.volume(), value, r.trigger(), r.value()))));
            y += 24;
        }
        if (rule.kind().approach()) {
            field(left, y, KEY + "seconds_before", Integer.toString(rule.value()), text -> number(text, value -> update(r -> with(r, r.kind(), r.station(), r.line(),
                r.category(), r.audio(), r.volume(), r.range(), r.trigger(), value))));
        } else if (rule.kind() == BroadcastRule.Kind.INTERIOR) {
            addRenderableWidget(CycleButton.<BroadcastRule.Trigger>builder(trigger -> Component.translatable(KEY + "trigger." + trigger.name().toLowerCase()))
                .withValues(BroadcastRule.Trigger.values()).withInitialValue(rule.trigger())
                .create(left, y, 190, 20, Component.translatable(KEY + "trigger"), (button, trigger) -> {
                    update(r -> with(r, r.kind(), r.station(), r.line(), r.category(), r.audio(), r.volume(), r.range(), trigger, r.value()));
                    rebuildWidgets();
                }));
            if (rule.trigger().takesValue) {
                EditBox value = new EditBox(font, left + 194, y, 126, 20, Component.empty());
                value.setValue(Integer.toString(rule.value()));
                value.setResponder(text -> number(text, number -> update(r -> with(r, r.kind(), r.station(), r.line(), r.category(), r.audio(),
                    r.volume(), r.range(), r.trigger(), number))));
                addRenderableWidget(value);
            }
        }
    }

    private void field(int left, int y, String key, String initial, java.util.function.Consumer<String> responder) {
        EditBox box = new EditBox(font, left + 110, y, 210, 20, Component.translatable(key));
        box.setMaxLength(BroadcastRule.MAX_PATTERN);
        box.setValue(initial);
        box.setResponder(responder);
        addRenderableWidget(box);
        labels.add(new Label(left, y + 6, Component.translatable(key)));
    }

    private record Label(int x, int y, Component text) { }

    private final List<Label> labels = new ArrayList<>();

    @Override
    protected void rebuildWidgets() {
        labels.clear();
        super.rebuildWidgets();
    }

    private static void number(String text, java.util.function.IntConsumer then) {
        try {
            then.accept(Integer.parseInt(text.strip()));
        } catch (NumberFormatException ignored) {
            // keeps the last good number while the box is being typed in
        }
    }

    private static String label(String id) {
        for (AudioClip clip : ClientAudio.clips()) {
            if (clip.id().equals(id)) {
                return clip.seconds() > 0 ? clip.name() + " (" + Math.round(clip.seconds()) + "s)" : clip.name();
            }
        }
        return id.substring(0, 8);
    }

    private void move(int by) {
        if (!rules.isEmpty()) {
            index = Math.floorMod(index + by, rules.size());
            rebuildWidgets();
        }
    }

    private void upload() {
        String picked;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(2);
            filters.put(stack.UTF8("*.wav")).put(stack.UTF8("*.ogg")).flip();
            picked = TinyFileDialogs.tinyfd_openFileDialog(Component.translatable(KEY + "upload").getString(), "", filters,
                Component.translatable(KEY + "file_type").getString(), false);
        }
        if (picked != null) {
            Path path = Path.of(picked);
            status = Component.translatable(KEY + "uploading", path.getFileName().toString());
            ClientAudio.upload(path, path.getFileName().toString());
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFF);
        int left = width / 2 - 160;
        graphics.drawString(font, rules.isEmpty() ? Component.translatable(KEY + "empty") : Component.literal((index + 1) + " / " + rules.size()), left + 50, 30, 0xCCCCCC);
        for (Label label : labels) {
            graphics.drawString(font, label.text(), label.x(), label.y(), 0xCCCCCC);
        }
        graphics.drawCenteredString(font, status, width / 2, height - 42, 0xFFFF55);
        if (!rules.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable(KEY + "hint." + (current().kind().platform ? "platform" : "interior")),
                width / 2, height - 54, 0x999999);
        }
    }

    @Override
    public void onClose() {
        ClientAudio.onUploaded(result -> { });
        Minecraft.getInstance().setScreen(null);
    }
}
