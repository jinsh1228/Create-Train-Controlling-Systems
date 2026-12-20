package net.createtraincontrol.lcd.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import net.createtraincontrol.client.ScrollFitScreen;
import net.createtraincontrol.lcd.network.SignCatalog;
import net.createtraincontrol.train.dispatch.SignRoutes;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Selects a line and then a station, leaving the sign's local draft editable. */
final class StationSignPickerScreen extends ScrollFitScreen {
    private static final int PAGE_SIZE = 32;
    private static int nextRequest;
    private static long lastSent;
    private final StationSignScreen parent;
    private final BlockPos pos;
    private final List<Button> rows = new ArrayList<>();
    private List<SignRoutes.Choice> options = List.of();
    private String route = "";
    private String routeLabel = "";
    private String filter = "";
    private int offset;
    private boolean more;
    private int pending;
    private long sendAt;
    private long deadline;
    private Component failure;
    private EditBox search;
    private Button previous, next, back, retry;
    private int left, top, panelWidth;

    StationSignPickerScreen(StationSignScreen parent, BlockPos pos) {
        super(StationSignScreen.label("auto_fill"));
        this.parent = parent;
        this.pos = pos;
        sendAt = Math.max(Util.getMillis(), lastSent + 300);
    }

    @Override
    protected int minHeight() {
        return 348;
    }

    @Override
    protected void layout() {
        panelWidth = Math.min(480, width - 16);
        left = (width - panelWidth) / 2;
        top = (height - 340) / 2;
        rows.clear();
        search = addRenderableWidget(new EditBox(font, left + 8, top + 24,
                panelWidth - 16, 18, StationSignScreen.label("search")));
        search.setMaxLength(128);
        search.setValue(filter);
        search.setHint(StationSignScreen.label("search"));
        search.setResponder(text -> {
            filter = text;
            offset = 0;
            queue(250);
        });
        int rowWidth = (panelWidth - 20) / 2;
        for (int i = 0; i < PAGE_SIZE; i++) {
            int index = i;
            rows.add(addRenderableWidget(Button.builder(Component.empty(), button -> choose(index))
                    .bounds(left + 8 + i % 2 * (rowWidth + 4), top + 48 + i / 2 * 16,
                            rowWidth, 15).build()));
        }
        int controlWidth = (panelWidth - 28) / 5;
        int y = top + 319;
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> page(-PAGE_SIZE))
                .bounds(left + 8, y, controlWidth, 17).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> page(PAGE_SIZE))
                .bounds(left + 12 + controlWidth, y, controlWidth, 17).build());
        retry = addRenderableWidget(Button.builder(StationSignScreen.label("retry"), button -> queue(0))
                .bounds(left + 16 + 2 * controlWidth, y, controlWidth, 17).build());
        back = addRenderableWidget(Button.builder(StationSignScreen.label("lines"), button -> changeRoute("", ""))
                .bounds(left + 20 + 3 * controlWidth, y, controlWidth, 17).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> onClose())
                .bounds(left + 24 + 4 * controlWidth, y, controlWidth, 17).build());
        updateRows();
    }

    private void queue(long delay) {
        // Immediately invalidate the old reply, including during the debounce.
        pending = 0;
        sendAt = Math.max(Util.getMillis() + delay, lastSent + 300);
        options = List.of();
        more = false;
        failure = null;
        updateRows();
    }

    private void page(int change) {
        offset = Math.max(0, offset + change);
        queue(0);
    }

    private void changeRoute(String key, String label) {
        route = key;
        routeLabel = label;
        offset = 0;
        filter = "";
        search.setValue("");
        queue(0);
    }

    @Override
    public void tick() {
        long now = Util.getMillis();
        if (sendAt >= 0 && now >= sendAt) {
            sendAt = -1;
            if (minecraft.getConnection() == null) {
                timeout();
                return;
            }
            if (++nextRequest == 0) {
                nextRequest++;
            }
            pending = nextRequest;
            deadline = now + 5000;
            lastSent = now;
            PacketDistributor.sendToServer(new SignCatalog.Request(pending, pos, route, filter, offset));
        } else if (pending != 0 && (now >= deadline || minecraft.getConnection() == null)) {
            timeout();
        }
    }

    private void timeout() {
        pending = 0;
        failure = StationSignScreen.label("timeout");
        updateRows();
    }

    static void receive(SignCatalog.Reply reply) {
        if (Minecraft.getInstance().screen instanceof StationSignPickerScreen picker
                && picker.pending != 0 && picker.pending == reply.request()) {
            picker.pending = 0;
            picker.options = reply.options();
            picker.more = reply.more();
            picker.updateRows();
        }
    }

    private void updateRows() {
        for (int i = 0; i < rows.size(); i++) {
            Button row = rows.get(i);
            row.visible = i < options.size();
            row.active = row.visible;
            if (row.visible) {
                String text = options.get(i).label();
                row.setMessage(Component.literal(font.plainSubstrByWidth(text, row.getWidth() - 8)));
                row.setTooltip(Tooltip.create(Component.literal(text)));
            }
        }
        previous.active = offset > 0 && pending == 0 && sendAt < 0;
        next.active = more;
        retry.active = failure != null;
        back.active = !route.isEmpty();
    }

    private void choose(int index) {
        if (index >= options.size()) {
            return;
        }
        var choice = options.get(index);
        if (route.isEmpty()) {
            changeRoute(choice.key(), choice.label());
            return;
        }
        try {
            var data = JsonParser.parseString(choice.data()).getAsJsonObject();
            try {
                supplement(data, new BoardSignPresets(minecraft.gameDirectory.toPath()).list());
            } catch (java.io.IOException unreadable) {
                com.mojang.logging.LogUtils.getLogger().warn("Cannot read saved station numbering", unreadable);
            }
            parent.replaceFields(data);
            onClose();
        } catch (com.google.gson.JsonParseException | IllegalStateException ex) {
            failure = StationSignScreen.label("invalid_choice");
            updateRows();
        }
    }

    /** Only fill unambiguous gaps from saved departure boards on the same line. */
    static void supplement(JsonObject data, List<BoardSignPresets.Preset> presets) {
        if (!data.has("lineName")) {
            return;
        }
        String name = data.remove("lineName").getAsString();
        for (String key : List.of("left", "here", "right")) {
            if (!data.has(key)) {
                continue;
            }
            var numbers = new java.util.HashSet<String>();
            var english = new java.util.HashSet<String>();
            for (var preset : presets) {
                var board = preset.signage();
                if (!board.has("line") || !board.has("stations")) {
                    continue;
                }
                var line = board.getAsJsonObject("line");
                if (!line.has("name") || !name.equals(line.get("name").getAsString())) {
                    continue;
                }
                for (var item : board.getAsJsonArray("stations")) {
                    var station = item.getAsJsonObject();
                    if (!data.get(key).equals(station.get("name"))) {
                        continue;
                    }
                    if (station.has("number")) {
                        String number = station.get("number").getAsString();
                        if (number.matches("[0-9]+") && line.has("letter")) {
                            number = line.get("letter").getAsString() + " " + number;
                        }
                        numbers.add(number);
                    }
                    if (station.has("en")) {
                        english.add(station.get("en").getAsString());
                    }
                }
            }
            if (!data.has(key + "Number") && numbers.size() == 1) {
                String number = numbers.iterator().next();
                if (number.length() <= 12) {
                    data.addProperty(key + "Number", number);
                }
            }
            if (!data.has(key + "En") && english.size() == 1) {
                data.addProperty(key + "En", english.iterator().next());
            }
        }
    }

    @Override
    protected void renderPanel(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int right = left + panelWidth;
        g.fill(left, top, right, top + 340, 0xff565c62);
        g.renderOutline(left, top, panelWidth, 340, 0xffaab1b6);
        g.fill(left + 5, top + 4, right - 5, top + 20, 0xff292e33);
        g.fill(left + 8, top + 7, left + 10, top + 17, 0xffe3b765);
        String heading = route.isEmpty() ? StationSignScreen.label("pick_line").getString()
                : StationSignScreen.label("pick_station").getString() + " / " + routeLabel;
        g.drawString(font, font.plainSubstrByWidth(heading, panelWidth - 24), left + 14, top + 8, 0xffedf0ed);
        g.fill(left + 5, top + 45, right - 5, top + 305, 0xff292e33);
        Component status = failure;
        if (status == null) {
            if (pending != 0 || sendAt >= 0) {
                status = StationSignScreen.label("loading");
            } else if (options.isEmpty()) {
                status = StationSignScreen.label("no_results");
            } else {
                status = Component.translatable("create_train_controlling_systems.lcd.station_sign.page",
                        offset / PAGE_SIZE + 1);
            }
        }
        g.drawCenteredString(font, status, width / 2, top + 307, failure == null ? 0xffedf0ed : 0xffffad8d);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
