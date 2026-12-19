package net.createtraincontrol.announce.client;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.createtraincontrol.announce.PlatformSpeakerBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** A platform speaker's settings: the station and platform whose broadcasts it plays. */
public final class SpeakerScreen extends Screen {
    private static final String KEY = "create_train_controlling_systems.speaker.";
    private final PlatformSpeakerBlock.Open open;
    /** "kind\tfirst words" of the broadcasts set with the console, less those removed here. */
    private final List<String> assigned;
    private String station;
    private String platform;

    public static void open(PlatformSpeakerBlock.Open open) {
        Minecraft.getInstance().setScreen(new SpeakerScreen(open));
    }

    private SpeakerScreen(PlatformSpeakerBlock.Open open) {
        super(Component.translatable("create_train_controlling_systems.screen.platform"));
        this.open = open;
        assigned = new java.util.ArrayList<>(open.assigned());
        station = open.station();
        platform = open.platform();
    }

    private List<String> stations() {
        Set<String> out = new LinkedHashSet<>();
        out.add("");
        out.addAll(open.stations());
        out.add(station);
        return new ArrayList<>(out);
    }

    private List<String> platforms() {
        Set<String> out = new LinkedHashSet<>();
        out.add("");
        for (int i = 0; i < open.stations().size(); i++) {
            if (open.stations().get(i).equals(station) && !open.platforms().get(i).isEmpty()) {
                out.add(open.platforms().get(i));
            }
        }
        out.add(platform);
        return new ArrayList<>(out);
    }

    @Override
    protected void init() {
        int left = width / 2 - 150;
        int y = height / 2 - 40;
        // a list with a search box: a button cycling through every station gets long as the stations grow
        Component shown = station.isEmpty() ? Component.translatable(KEY + "nearest") : Component.literal(station);
        addRenderableWidget(Button.builder(Component.translatable(KEY + "station").append(": ").append(shown),
            button -> minecraft.setScreen(new StationPickerScreen(this, stations(), station, picked -> {
                if (!picked.equals(station)) {
                    station = picked;
                    platform = "";
                }
            }))).bounds(left, y, 300, 20).build());
        y += 24;
        if (station.isEmpty()) {
            // an unset speaker keeps the old way: the nearest station, and a platform name typed in for {platform}
            EditBox box = new EditBox(font, left + 100, y, 200, 20, Component.translatable(KEY + "platform_name"));
            box.setMaxLength(128);
            box.setValue(platform);
            box.setResponder(text -> platform = text);
            addRenderableWidget(box);
        } else {
            addRenderableWidget(CycleButton.<String>builder(name -> name.isEmpty() ? Component.translatable(KEY + "all") : Component.literal(name))
                .withValues(platforms()).withInitialValue(platform)
                .create(left, y, 300, 20, Component.translatable(KEY + "platform"), (button, value) -> platform = value));
        }
        for (int i = 0; i < assigned.size(); i++) {
            String line = assigned.get(i);
            boolean off = line.endsWith("\t\toff");
            int at = i;
            addRenderableWidget(Button.builder(Component.translatable(KEY + (off ? "assigned.restore" : "assigned.remove")), button -> {
                String kind = line.split("\t", 2)[0];
                PacketDistributor.sendToServer(new PlatformSpeakerBlock.Unassign(open.pos(), kind));
                // as the server does: a removed broadcast leaves the kind silent, removing that plays them all again
                if (off) {
                    assigned.remove(at);
                } else {
                    assigned.set(at, kind + "\t\toff");
                }
                rebuildWidgets();
            }).bounds(width / 2 + 104, height / 2 + 79 + i * 14, 46, 13).build());
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> {
            PacketDistributor.sendToServer(new PlatformSpeakerBlock.Assign(open.pos(), station, platform));
            onClose();
        }).bounds(width / 2 - 50, height / 2 + 40, 100, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 62, 0xFFFFFF);
        if (station.isEmpty()) {
            graphics.drawString(font, Component.translatable(KEY + "platform_name"), width / 2 - 150, height / 2 - 10, 0xCCCCCC);
        }
        graphics.drawWordWrap(font, Component.translatable(KEY + (station.isEmpty() ? "hint.nearest" : "hint")), width / 2 - 150,
            height / 2 + 12, 300, station.isEmpty() ? 0xFFAA55 : 0x999999);
        graphics.drawString(font, Component.translatable(KEY + (assigned.isEmpty() ? "assigned.none" : "assigned")),
            width / 2 - 150, height / 2 + 68, 0xCCCCCC);
        for (int i = 0; i < assigned.size(); i++) {
            String[] f = assigned.get(i).split("\t", 3);
            boolean off = f.length > 2;
            graphics.drawString(font, font.plainSubstrByWidth(Component.translatable("create_train_controlling_systems.broadcast.kind." + f[0])
                .getString() + ": " + (off ? Component.translatable(KEY + "assigned.off").getString() : f.length > 1 ? f[1] : ""), 236),
                width / 2 - 140, height / 2 + 82 + i * 14, off ? 0xFF8888 : 0xFFFFFF);
        }
    }
}
