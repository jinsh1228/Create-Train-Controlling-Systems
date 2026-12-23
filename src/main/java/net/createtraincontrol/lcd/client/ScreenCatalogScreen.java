package net.createtraincontrol.lcd.client;

import net.createtraincontrol.screen.client.ScreenClient;

import net.createtraincontrol.lcd.ScreenCatalog;
import net.createtraincontrol.lcd.StationSign;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.createtraincontrol.screen.DisplayContent;
import net.createtraincontrol.screen.client.NativeRenderer;

import java.util.ArrayList;
import java.util.List;

final class ScreenCatalogScreen extends Screen {
    private final LcdScreen editor;
    private final DisplayContent original;
    private final List<Button> rows = new ArrayList<>();
    private ScreenCatalog.Entry selected;
    private DisplayContent preview;
    private Button use;
    private int left;
    private int top;
    private int panelWidth;
    private int listWidth;
    /** The list scrolls inside the panel: there are more screens than fit. */
    private int scroll;

    ScreenCatalogScreen(LcdScreen editor) {
        super(ScreenCatalog.label("title"));
        this.editor = editor;
        original = editor.selectedContent();
        selected = ScreenCatalog.find(original.screen());
        preview = selected == null ? null : original;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(440, width - 12);
        left = (width - panelWidth) / 2;
        top = (height - 236) / 2;
        listWidth = (panelWidth - 36) / 2;
        rows.clear();
        for (var entry : ScreenCatalog.ENTRIES) {
            rows.add(addRenderableWidget(Button.builder(entry.name(), button -> select(entry))
                    .bounds(left + 12, 0, listWidth, 18)
                    .tooltip(Tooltip.create(Component.empty().append(entry.description()).append("\n" + entry.id())))
                    .build()));
        }
        int at = selected == null ? -1 : ScreenCatalog.ENTRIES.indexOf(selected);
        if (at >= 0) {
            // the chosen screen in view
            scroll = Math.max(0, rowOffset(at) + 18 - (listBottom() - listTop()));
        }
        layoutRows();
        use = addRenderableWidget(Button.builder(ScreenCatalog.label("use"), button -> {
            editor.useScreen(selected.id());
            onClose();
        }).bounds(left + panelWidth - 144, top + 211, 62, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(left + panelWidth - 76, top + 211, 64, 18).build());
        updateButtons();
    }

    private int listTop() {
        return top + 27;
    }

    private int listBottom() {
        return top + 229;
    }

    /** Where row {@code index} is below the top of the list, unscrolled: each group starts with its 12 px heading. */
    private static int rowOffset(int index) {
        int y = 0;
        String group = null;
        for (int i = 0; i <= index; i++) {
            var entry = ScreenCatalog.ENTRIES.get(i);
            if (!entry.group().equals(group)) {
                group = entry.group();
                y += 12;
            }
            if (i < index) {
                y += 21;
            }
        }
        return y;
    }

    private int maxScroll() {
        int content = ScreenCatalog.ENTRIES.isEmpty() ? 0 : rowOffset(ScreenCatalog.ENTRIES.size() - 1) + 18;
        return Math.max(0, content - (listBottom() - listTop()));
    }

    /** Moves the rows by the scroll; those not wholly inside the list are hidden. */
    private void layoutRows() {
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        for (int i = 0; i < rows.size(); i++) {
            int y = listTop() + rowOffset(i) - scroll;
            rows.get(i).setY(y);
            rows.get(i).visible = y >= listTop() && y + 18 <= listBottom();
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX < left + 12 + listWidth + 6 && maxScroll() > 0) {
            scroll -= (int) Math.round(scrollY * 21);
            layoutRows();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void select(ScreenCatalog.Entry entry) {
        selected = entry;
        preview = StationSign.select(original, entry.id());
        updateButtons();
    }

    private void updateButtons() {
        for (int i = 0; i < rows.size(); i++) {
            var entry = ScreenCatalog.ENTRIES.get(i);
            rows.get(i).setMessage(Component.literal(entry.equals(selected) ? "> " : "").append(entry.name()));
        }
        use.active = selected != null;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(left, top, left + panelWidth, top + 236, 0xff565c62);
        graphics.renderOutline(left, top, panelWidth, 236, 0xffaab1b6);
        graphics.fill(left + 5, top + 5, left + panelWidth - 5, top + 21, 0xff292e33);
        graphics.drawString(font, title, left + 12, top + 9, 0xffedf0ed);
        String group = null;
        for (int i = 0; i < ScreenCatalog.ENTRIES.size(); i++) {
            var entry = ScreenCatalog.ENTRIES.get(i);
            if (!entry.group().equals(group)) {
                group = entry.group();
                int y = listTop() + rowOffset(i) - 12 - scroll;
                if (y >= listTop() && y + 9 <= listBottom()) {
                    graphics.drawString(font, ScreenCatalog.label("group." + group), left + 12, y, 0xffe3b765);
                }
            }
        }
        if (maxScroll() > 0) {
            // a scroll bar beside the list
            int track = listBottom() - listTop();
            int bar = Math.max(12, track * track / (track + maxScroll()));
            int barTop = listTop() + (track - bar) * scroll / maxScroll();
            graphics.fill(left + 13 + listWidth, listTop(), left + 16 + listWidth, listBottom(), 0x40000000);
            graphics.fill(left + 13 + listWidth, barTop, left + 16 + listWidth, barTop + bar, 0xc0ffffff);
        }
        int y;
        int x = left + listWidth + 24;
        int previewWidth = panelWidth - listWidth - 36;
        int previewHeight = previewWidth / 2;
        int previewTop = top + 27;
        graphics.fill(x - 1, previewTop - 1, x + previewWidth + 1, previewTop + previewHeight + 1, 0xff292e33);
        if (preview == null) {
            graphics.drawWordWrap(font, ScreenCatalog.label("choose"), x + 6, previewTop + 8, previewWidth - 12, 0xffc4ccd1);
            return;
        }
        var context = LedGlyphs.context(preview, StationDataClient.context(preview));
        var texture = ScreenClient.SCREENS.texture(preview, context, 2, 1, NativeRenderer.MAX_SCALE);
        String error = ScreenClient.SCREENS.error(preview, context, 2, 1);
        if (texture != null) {
            graphics.blit(texture, x, previewTop, previewWidth, previewHeight, 0, 0,
                    NativeRenderer.WIDTH, NativeRenderer.HEIGHT, NativeRenderer.WIDTH, NativeRenderer.HEIGHT);
        } else {
            graphics.enableScissor(x, previewTop, x + previewWidth, previewTop + previewHeight);
            graphics.drawWordWrap(font, error == null ? ScreenCatalog.label("loading") : Component.literal(error),
                    x + 6, previewTop + 8, previewWidth - 12, error == null ? 0xffc4ccd1 : 0xffffad8d);
            graphics.disableScissor();
        }
        y = previewTop + previewHeight + 8;
        graphics.drawString(font, font.plainSubstrByWidth(selected.name().getString(), previewWidth), x, y, 0xffedf0ed);
        graphics.enableScissor(x, y + 13, x + previewWidth, top + 188);
        graphics.drawWordWrap(font, selected.description(), x, y + 13, previewWidth, 0xffc4ccd1);
        graphics.disableScissor();
        graphics.drawString(font, font.plainSubstrByWidth(selected.id(), previewWidth), x, top + 193, 0xffc4ccd1);
    }

    @Override public void onClose() { minecraft.setScreen(editor); }
    @Override public boolean isPauseScreen() { return false; }
}
