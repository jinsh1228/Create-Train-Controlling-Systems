package net.createtraincontrol.lcd.client;

import net.createtraincontrol.screen.client.ScreenClient;

import com.mojang.logging.LogUtils;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.createtraincontrol.screen.DisplayContent;
import net.createtraincontrol.lcd.design.DesignLibrary;
import net.createtraincontrol.lcd.design.DesignPackage;
import net.createtraincontrol.screen.ScreenDocument;
import net.createtraincontrol.lcd.network.DesignPayloads;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

final class ServerDesignScreen extends Screen {
    private static final int ROWS = 5;
    private final LcdScreen editor;
    private final List<Button> rows = new ArrayList<>();
    private List<DesignPayloads.Info> designs = List.of();
    private String selected;
    private String source;
    private int page;
    private int left;
    private int top;
    private int panelWidth;
    private Component status;
    private EditBox sourceField;
    private Button previous;
    private Button next;
    private Button use;
    private Button update;
    private Button delete;
    private Button upload;
    private Button file;
    private Button folder;
    private boolean choosing;

    ServerDesignScreen(LcdScreen editor) {
        super(label("title"));
        this.editor = editor;
        source = editor.selectedScreen();
        var info = TrainLcdClient.DESIGNS.info(source);
        if (info != null) {
            selected = info.id();
            source = info.source();
        }
    }

    static Component label(String key, Object... arguments) {
        return Component.translatable("create_train_controlling_systems.lcd.designs." + key, arguments);
    }

    @Override
    protected void init() {
        panelWidth = Math.min(356, width - 12);
        left = (width - panelWidth) / 2;
        top = (height - 236) / 2;
        rows.clear();
        for (int i = 0; i < ROWS; i++) {
            int row = i;
            rows.add(addRenderableWidget(Button.builder(Component.empty(), button -> {
                var info = designs.get(page * ROWS + row);
                selected = info.id();
                sourceField.setValue(info.source());
                updateButtons();
            }).bounds(left + 12, top + 26 + i * 19, panelWidth - 24, 18).build()));
        }
        previous = addRenderableWidget(Button.builder(Component.literal("<"), button -> changePage(-1))
                .bounds(left + 12, top + 125, 20, 17).build());
        next = addRenderableWidget(Button.builder(Component.literal(">"), button -> changePage(1))
                .bounds(left + 35, top + 125, 20, 17).build());
        use = addRenderableWidget(Button.builder(label("use"), button -> {
            editor.useServerDesign(selected);
            onClose();
        }).bounds(left + panelWidth - 204, top + 125, 60, 17).build());
        update = addRenderableWidget(Button.builder(label("update"), button -> {
                    var info = TrainLcdClient.DESIGNS.info(selected);
                    if (DesignPackage.isPackageSource(info.source())) choose(false, info);
                    else upload(true);
                })
                .bounds(left + panelWidth - 138, top + 125, 60, 17).build());
        delete = addRenderableWidget(Button.builder(label("delete"), button -> delete())
                .bounds(left + panelWidth - 72, top + 125, 60, 17).build());
        sourceField = new EditBox(font, left + 12, top + 163, panelWidth - 102, 17, label("source"));
        sourceField.setMaxLength(DisplayContent.MAX_ID);
        sourceField.setValue(source);
        sourceField.setResponder(value -> { source = value; updateButtons(); });
        sourceField.setTooltip(Tooltip.create(label("source_hint")));
        addRenderableWidget(sourceField);
        upload = addRenderableWidget(Button.builder(label("upload"), button -> upload(false))
                .bounds(left + panelWidth - 84, top + 163, 72, 17).build());
        file = addRenderableWidget(Button.builder(label("file"), button -> choose(false, null))
                .tooltip(Tooltip.create(label("package_hint"))).bounds(left + 12, top + 211, 90, 18).build());
        folder = addRenderableWidget(Button.builder(label("folder"), button -> choose(true, null))
                .tooltip(Tooltip.create(label("package_hint"))).bounds(left + 106, top + 211, 90, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(left + panelWidth - 84, top + 211, 72, 18).build());
        refresh();
    }

    private void changePage(int direction) {
        page += direction;
        updateButtons();
    }

    private void refresh() {
        designs = TrainLcdClient.DESIGNS.list();
        page = Math.min(page, Math.max(0, designs.size() - 1) / ROWS);
        if (selected != null && TrainLcdClient.DESIGNS.info(selected) == null) selected = null;
        updateButtons();
    }

    private void updateButtons() {
        boolean busy = TrainLcdClient.DESIGNS.busy();
        for (int i = 0; i < rows.size(); i++) {
            Button button = rows.get(i);
            int index = page * ROWS + i;
            button.visible = index < designs.size();
            button.active = !busy;
            if (!button.visible) continue;
            var info = designs.get(index);
            String text = (info.id().equals(selected) ? "> " : "") + info.source() + " — " + info.ownerName();
            button.setMessage(Component.literal(font.plainSubstrByWidth(text, panelWidth - 36)));
            button.setTooltip(Tooltip.create(Component.literal(info.source() + " / " + info.ownerName() + " / " + info.size() / 1024 + " KiB")));
        }
        var info = TrainLcdClient.DESIGNS.info(selected);
        boolean owned = info != null && (info.owner().equals(minecraft.player.getUUID()) || minecraft.player.hasPermissions(2));
        previous.active = !busy && page > 0;
        next.active = !busy && (page + 1) * ROWS < designs.size();
        use.active = !busy && info != null;
        update.active = !busy && owned && source.equals(info.source());
        delete.active = !busy && owned;
        upload.active = !busy && !source.isBlank() && !DesignLibrary.isServerId(source) && !DesignPackage.isPackageSource(source);
        file.active = !busy && !choosing;
        folder.active = !busy && !choosing;
        sourceField.setEditable(!busy);
    }

    private void upload(boolean replaceSelected) {
        try {
            String canonical = new DisplayContent(source, "{}").screen();
            var document = new ScreenDocument(ScreenClient.SCREENS.localPage(canonical).html().getBytes(StandardCharsets.UTF_8));
            send(canonical, replaceSelected ? selected : DesignLibrary.id(minecraft.player.getUUID(), canonical), document);
        } catch (IOException | IllegalArgumentException exception) {
            LogUtils.getLogger().warn("Cannot upload LCD design {}", source, exception);
            status = label("local_error");
        }
    }

    /** Opens the OS file or folder picker off the render thread; {@code replace} re-uploads that design. */
    private void choose(boolean directory, DesignPayloads.Info replace) {
        choosing = true;
        updateButtons();
        CompletableFuture.supplyAsync(() -> {
            String title = label(directory ? "folder" : "file").getString();
            // tinyfd rejects a null default path; start in the home folder.
            String start = System.getProperty("user.home") + java.io.File.separator;
            if (directory) return TinyFileDialogs.tinyfd_selectFolderDialog(title, start);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var filters = stack.mallocPointer(3);
                filters.put(stack.UTF8("*.html")).put(stack.UTF8("*.htm")).put(stack.UTF8("*.zip")).flip();
                return TinyFileDialogs.tinyfd_openFileDialog(title, start, filters, "HTML / ZIP", false);
            }
        }).whenComplete((path, error) -> minecraft.execute(() -> {
            choosing = false;
            if (error != null) LogUtils.getLogger().warn("Cannot open file picker", error);
            if (path != null && minecraft.screen == this) uploadPackage(Path.of(path), replace);
            else if (minecraft.screen == this) updateButtons();
        }));
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (!TrainLcdClient.DESIGNS.busy() && !choosing && !paths.isEmpty()) uploadPackage(paths.getFirst(), null);
    }

    private void uploadPackage(Path path, DesignPayloads.Info replace) {
        try {
            var document = new ScreenDocument(DesignPackage.bundle(path));
            String canonical = replace == null ? DesignPackage.source(path) : replace.source();
            send(canonical, replace == null ? DesignLibrary.id(minecraft.player.getUUID(), canonical) : replace.id(), document);
        } catch (DesignPackage.Problem problem) {
            status = Component.translatable(problem.getMessage(), problem.detail);
        } catch (IllegalArgumentException exception) {
            status = Component.translatable(exception.getMessage());
        } catch (IOException exception) {
            LogUtils.getLogger().warn("Cannot read LCD package {}", path, exception);
            status = label("package_read", String.valueOf(path.getFileName()));
        }
        updateButtons();
    }

    private void send(String canonical, String id, ScreenDocument document) {
        var previous = TrainLcdClient.DESIGNS.info(id);
        Runnable action = () -> {
            status = null;
            TrainLcdClient.DESIGNS.upload(canonical, id, previous == null ? "" : previous.hash(), document, result -> {
                status = result.error().isEmpty() ? label("uploaded") : Component.translatable(result.error());
                if (result.error().isEmpty()) {
                    // Keep the ID field on the uploaded design so the list selection and the Update button agree.
                    selected = result.id();
                    sourceField.setValue(canonical);
                }
                refresh();
            });
            updateButtons();
        };
        if (previous == null) action.run();
        else confirm("update", label("update_prompt", previous.source(), previous.ownerName()), action);
    }

    private void delete() {
        var info = TrainLcdClient.DESIGNS.info(selected);
        if (info == null) return;
        confirm("delete", label("delete_prompt", info.source()), () -> TrainLcdClient.DESIGNS.delete(info, result -> {
            status = result.error().isEmpty() ? label("deleted") : Component.translatable(result.error());
            refresh();
        }));
    }

    private void confirm(String action, Component prompt, Runnable run) {
        minecraft.setScreen(new ConfirmScreen(confirmed -> {
            minecraft.setScreen(this);
            if (confirmed) run.run();
        }, label(action), prompt));
    }

    @Override
    public void tick() {
        refresh();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(left, top, left + panelWidth, top + 236, 0xff565c62);
        graphics.renderOutline(left, top, panelWidth, 236, 0xffaab1b6);
        graphics.fill(left + 5, top + 5, left + panelWidth - 5, top + 21, 0xff292e33);
        graphics.drawString(font, title, left + 12, top + 9, 0xffedf0ed);
        if (designs.isEmpty()) graphics.drawCenteredString(font, label("empty"), width / 2, top + 65, 0xffedf0ed);
        graphics.drawString(font, (page + 1) + "/" + (Math.max(0, designs.size() - 1) / ROWS + 1), left + 61, top + 130, 0xffedf0ed);
        graphics.drawString(font, label("source"), left + 12, top + 151, 0xffedf0ed);
        Component message = TrainLcdClient.DESIGNS.busy() ? label("sending", TrainLcdClient.DESIGNS.progress()) : status;
        if (message != null) graphics.drawWordWrap(font, message, left + 12, top + 187, panelWidth - 24, 0xffedf0ed);
    }

    @Override public void onClose() { minecraft.setScreen(editor); }
    @Override public boolean isPauseScreen() { return false; }
}
