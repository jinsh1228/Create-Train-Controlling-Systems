package net.createtraincontrol.lcd.client;

import net.createfrontier.screen.client.ScreenClient;

import net.createtraincontrol.lcd.ScreenCatalog;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.createfrontier.screen.DisplayContent;
import net.createfrontier.screen.client.NativeRenderer;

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
        int y = top + 27;
        String group = null;
        for (var entry : ScreenCatalog.ENTRIES) {
            if (!entry.group().equals(group)) {
                group = entry.group();
                y += 12;
            }
            rows.add(addRenderableWidget(Button.builder(entry.name(), button -> select(entry))
                    .bounds(left + 12, y, listWidth, 18)
                    .tooltip(Tooltip.create(Component.empty().append(entry.description()).append("\n" + entry.id())))
                    .build()));
            y += 21;
        }
        use = addRenderableWidget(Button.builder(ScreenCatalog.label("use"), button -> {
            editor.useScreen(selected.id());
            onClose();
        }).bounds(left + panelWidth - 144, top + 211, 62, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(left + panelWidth - 76, top + 211, 64, 18).build());
        updateButtons();
    }

    private void select(ScreenCatalog.Entry entry) {
        selected = entry;
        preview = new DisplayContent(entry.id(), original.data());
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
        int y = top + 27;
        String group = null;
        for (var entry : ScreenCatalog.ENTRIES) {
            if (!entry.group().equals(group)) {
                group = entry.group();
                graphics.drawString(font, ScreenCatalog.label("group." + group), left + 12, y, 0xffe3b765);
                y += 12;
            }
            y += 21;
        }
        int x = left + listWidth + 24;
        int previewWidth = panelWidth - listWidth - 36;
        int previewHeight = previewWidth / 2;
        int previewTop = top + 27;
        graphics.fill(x - 1, previewTop - 1, x + previewWidth + 1, previewTop + previewHeight + 1, 0xff292e33);
        if (preview == null) {
            graphics.drawWordWrap(font, ScreenCatalog.label("choose"), x + 6, previewTop + 8, previewWidth - 12, 0xffc4ccd1);
            return;
        }
        var context = StationDataClient.context(preview);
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
