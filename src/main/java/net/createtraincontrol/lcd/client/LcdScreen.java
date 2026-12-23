package net.createtraincontrol.lcd.client;

import net.createtraincontrol.screen.client.ScreenClient;
import net.createtraincontrol.lcd.ScreenCatalog;
import net.createtraincontrol.lcd.StationSign;
import net.createtraincontrol.registry.CTBlocks;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.copycat.CopycatModel;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.createtraincontrol.screen.DisplayContent;
import net.createtraincontrol.lcd.DisplayPanel;
import net.createtraincontrol.lcd.LcdMountBounds;
import net.createtraincontrol.lcd.MaterialDesign;
import net.createtraincontrol.lcd.ScreenSettings;
import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.block.LcdBlockEntity;
import net.createtraincontrol.lcd.network.SetLayoutPayload;
import net.createtraincontrol.lcd.network.SetLayoutResultPayload;
import net.createtraincontrol.lcd.train.StationTarget;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class LcdScreen extends Screen {
    private static int nextRequestId;
    private static final String[] FIELDS = {"x", "y", "width", "height", "yaw", "pitch", "roll", "thickness", "depth"};
    private static final int METAL = 0xff565c62;
    private static final int PANEL = 0xff292e33;
    private static final int INK = 0xffedf0ed;
    private static final int MUTED = 0xffc4ccd1;
    private static final int CYAN = 0xff73e6ef;
    private static final int BRASS = 0xffe3b765;
    private final BlockPos pos;
    private final BlockState originalState;
    private final int includedDisplays;
    private final int originalBaseThickness;
    private final int originalTopThickness;
    private final int originalBrightness;
    private int brightness;
    private final LcdMountBounds originalFrame;
    /** The mount's extent when set by hand; null while it follows the displays. */
    private LcdMountBounds frame;
    private final List<DisplayPanel> original;
    private final List<DisplayPanel> panels;
    private final BlockState originalMaterial;
    private final MaterialDesign originalMaterialDesign;
    private MaterialDesign materialDesign;
    private BlockState material;
    private ItemStack materialIcon;
    private final List<Button> tabs = new ArrayList<>();
    private final Deque<Draft> undoHistory = new ArrayDeque<>();
    private final EditBox[] values = new EditBox[FIELDS.length];
    private EditBox screenId;
    private EditBox baseThicknessField;
    private EditBox topThicknessField;
    private AbstractSliderButton brightnessSlider;
    private int baseThickness;
    private int topThickness;
    private Button add;
    private Button remove;
    private Button duplicate;
    private Button align;
    private Button undo;
    private Button autoFrame;
    private Button apply;
    private Button presets;
    private Button serverDesigns;
    private Button catalog;
    private Button stationSettings;
    private Button routeSettings;
    private Button boardSign;
    private Button stationSign;
    private final List<Button> signTools = new ArrayList<>();
    private Button printed;
    private Button cancel;
    private int pendingRequest;
    private long applyDeadline;
    private Component applyFailure;
    private boolean reopenRequired;
    private int selected;
    private int canvasLeft;
    private int canvasRight;
    private int inspector;
    private int canvasBottom;
    private float scale;
    private LcdMountBounds mountBounds;
    private BlockState previewState;
    private BlockState previewMaterial;
    private LcdMountBounds previewBounds;
    private BakedModel previewModel;
    private List<BakedQuad> mountQuads = List.of();
    private boolean loading;
    private Component error;
    private LcdDrag drag;
    private Draft dragStart;
    private boolean orbiting;
    /** The mount is selected instead of a display: its outline and two depth handles are shown. Only the view uses this. */
    private boolean mountSelected;
    /** 1 while the mount's upper depth handle is dragged, -1 for the lower one, 0 otherwise. */
    private int depthDrag;
    private int depthStart;
    /** How far the dragged depth handle moves for one step of its depth: it sits on the mount's edge, not at y = 3 or 13. */
    private float depthGain;
    /** The mount's extent when one of its size handles was pressed, and that handle in the mount's own frame; null otherwise. */
    private LcdMountBounds frameStart;
    private int frameHandleX;
    private int frameHandleY;
    private double grabX;
    private double grabY;
    // The view survives init(): returning from a settings screen or undoing must not turn it back.
    private float viewYaw;
    private float viewPitch;
    private float zoom = 1;
    /** The mount's own frame in sixteenths of a block to screen pixels; drawing and picking both use it. */
    private final Matrix4f view = new Matrix4f();
    private final Vector3f pivot = new Vector3f();
    private int[] wallRange = new int[0];
    private List<WallBlock> wall = List.of();

    private record Draft(List<DisplayPanel> panels, int top, int bottom, BlockState material,
                         MaterialDesign materialDesign, int selected, int brightness, LcdMountBounds frame) {}

    /** A block of the wall behind the mount, at its offset from the LCD in world axes. */
    private record WallBlock(BlockState state, BlockPos pos, int x, int y, int z, Map<RenderType, List<BakedQuad>> quads) {}

    public LcdScreen(LcdBlockEntity lcd) {
        super(label("title"));
        pos = lcd.getBlockPos();
        originalState = lcd.getBlockState();
        includedDisplays = lcd.includedDisplays();
        originalBaseThickness = lcd.baseThickness();
        originalTopThickness = lcd.topThickness();
        originalBrightness = lcd.brightness();
        brightness = originalBrightness;
        originalFrame = lcd.frame();
        frame = originalFrame;
        baseThickness = originalBaseThickness;
        topThickness = originalTopThickness;
        original = List.copyOf(lcd.panels());
        panels = new ArrayList<>(original);
        originalMaterial = lcd.getMaterial();
        originalMaterialDesign = lcd.hasCustomMaterial() ? MaterialDesign.capture(originalMaterial, lcd.getConsumedItem()) : null;
        materialDesign = originalMaterialDesign;
        material = originalMaterial;
        materialIcon = materialDesign == null ? ItemStack.EMPTY : new ItemStack(material.getBlock());
        selected = lcd.selected();
    }

    private static Component label(String key) {
        return Component.translatable("create_train_controlling_systems.lcd.layout." + key);
    }

    @Override
    protected void init() {
        canvasLeft = 54;
        inspector = width - 130;
        canvasRight = inspector - 6;
        canvasBottom = height - 28;
        tabs.clear();
        for (int i = 0; i < DisplayPanel.MAX_PANELS; i++) {
            int index = i;
            var name = Component.translatable("create_train_controlling_systems.lcd.layout.panel", Character.toString('A' + i));
            tabs.add(addRenderableWidget(Button.builder(name, button -> {
                mountSelected = false;
                select(index);
            })
                    .bounds(10, 48 + i * 15, 37, 14).build()));
        }
        add = addRenderableWidget(Button.builder(Component.literal("+"), button -> addPanel())
                .bounds(10, 30, 18, 15).tooltip(Tooltip.create(label("add"))).build());
        remove = addRenderableWidget(Button.builder(Component.literal("-"), button -> removePanel())
                .bounds(29, 30, 18, 15).tooltip(Tooltip.create(label("remove"))).build());
        duplicate = addRenderableWidget(Button.builder(label("duplicate"), button -> duplicatePanel())
                .bounds(10, 170, 37, 12).tooltip(Tooltip.create(label("duplicate_hint"))).build());
        align = addRenderableWidget(Button.builder(label("align"), button -> alignPanels())
                .bounds(10, 184, 37, 12).tooltip(Tooltip.create(label("align_hint"))).build());
        undo = addRenderableWidget(Button.builder(label("undo"), button -> undo())
                .bounds(10, 198, 37, 12).tooltip(Tooltip.create(label("undo_hint"))).build());
        addRenderableWidget(Button.builder(label("front"), button -> {
            zoom = 1;
            orbit(0, 0);
        }).bounds(canvasLeft + 3, 25, 43, 16).tooltip(Tooltip.create(label("front_hint"))).build());
        autoFrame = addRenderableWidget(Button.builder(label("frame_auto"), button -> {
            var before = draft();
            frame = null;
            fit();
            updateButtons(error);
            remember(before);
        }).bounds(canvasLeft + 153, 25, 58, 16).tooltip(Tooltip.create(label("frame_auto_hint"))).build());
        presets = addRenderableWidget(Button.builder(LcdPresetScreen.label("title"), button ->
                minecraft.setScreen(new LcdPresetScreen(this, new LcdPresets(minecraft.gameDirectory.toPath()))))
                .bounds(width - 83, 6, 73, 16).build());
        serverDesigns = addRenderableWidget(Button.builder(ServerDesignScreen.label("title"), button ->
                minecraft.setScreen(new ServerDesignScreen(this))).bounds(width - 160, 6, 73, 16).build());
        stationSettings = addRenderableWidget(Button.builder(StationSettingsScreen.label("open"), button ->
                minecraft.setScreen(new StationSettingsScreen(this))).bounds(width - 223, 6, 59, 16)
                .tooltip(Tooltip.create(StationSettingsScreen.label("title"))).build());
        stationSign = addRenderableWidget(Button.builder(StationSignScreen.label("title"), button ->
                minecraft.setScreen(new StationSignScreen(this))).bounds(width - 223, 6, 59, 16).build());
        boardSign = addRenderableWidget(Button.builder(BoardSignScreen.label("open"), button ->
                minecraft.setScreen(new BoardSignScreen(this))).bounds(width - 286, 6, 59, 16)
                .tooltip(Tooltip.create(BoardSignScreen.label("title"))).build());
        routeSettings = addRenderableWidget(Button.builder(RouteSettingsScreen.label("open"), button ->
                minecraft.setScreen(new RouteSettingsScreen(this))).bounds(width - 223, 6, 59, 16)
                .tooltip(Tooltip.create(RouteSettingsScreen.label("automatic_permission"))).build());
        catalog = addRenderableWidget(Button.builder(ScreenCatalog.label("open"), button ->
                minecraft.setScreen(new ScreenCatalogScreen(this))).bounds(inspector + 75, 25, 44, 13)
                .tooltip(Tooltip.create(ScreenCatalog.label("title"))).build());
        screenId = field(inspector, 41, 119, Component.translatable("create_train_controlling_systems.lcd.screen_id"), DisplayContent.MAX_ID);
        for (int i = 0; i < FIELDS.length; i++) {
            values[i] = field(inspector + (i % 2) * 61, 63 + (i / 2) * 22, 57, label(FIELDS[i]), 14);
        }
        printed = addRenderableWidget(Button.builder(Component.empty(), button -> togglePrinted())
                .bounds(inspector + 61, 151, 57, 13).tooltip(Tooltip.create(label("printed_hint"))).build());
        topThicknessField = field(inspector, 173, 57, label("top_thickness"), 14);
        baseThicknessField = field(inspector + 61, 173, 57, label("bottom_thickness"), 14);
        topThicknessField.setTooltip(Tooltip.create(label("mount_depth_hint")));
        baseThicknessField.setTooltip(Tooltip.create(label("mount_depth_hint")));
        loading = true;
        topThicknessField.setValue(Integer.toString(topThickness));
        baseThicknessField.setValue(Integer.toString(baseThickness));
        loading = false;
        brightnessSlider = addRenderableWidget(new AbstractSliderButton(canvasLeft + 50, 25, 100, 16, Component.empty(), brightness / 100.0) {
            private Draft before;

            {
                updateMessage();
            }

            @Override
            protected void updateMessage() {
                setMessage(Component.translatable("create_train_controlling_systems.lcd.layout.brightness", (int) Math.round(value * 100)));
            }

            @Override
            protected void applyValue() {
                brightness = (int) Math.round(value * 100);
            }

            @Override
            public void onClick(double mouseX, double mouseY) {
                before = draft();
                super.onClick(mouseX, mouseY);
            }

            @Override
            public void onRelease(double mouseX, double mouseY) {
                super.onRelease(mouseX, mouseY);
                // One undo step for the whole slide.
                if (before != null) remember(before);
                before = null;
            }
        });
        signTools.clear();
        signTool("smaller", () -> resizeSign(0.8f));
        signTool("larger", () -> resizeSign(1.25f));
        signTool("up", () -> tiltSign(true));
        signTool("down", () -> tiltSign(false));
        apply = addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> submit())
                .bounds(width - 67, height - 23, 57, 18).build());
        cancel = addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> onClose())
                .bounds(width - 129, height - 23, 57, 18).build());
        select(selected);
        fit();
    }

    private void signTool(String key, Runnable action) {
        signTools.add(addRenderableWidget(Button.builder(StationSignScreen.label(key), button -> action.run())
                .bounds(canvasLeft + 49 + 25 * signTools.size(), 25, 24, 16)
                .tooltip(Tooltip.create(StationSignScreen.label(key + "_hint"))).build()));
    }

    private void resizeSign(float factor) {
        var before = draft();
        var panel = panels.get(selected);
        factor = Mth.clamp(factor, 0.5f / Math.min(panel.width(), panel.height()),
                64f / Math.max(panel.width(), panel.height()));
        float w = Mth.clamp(panel.width() * factor, 0.5f, 64f);
        float h = Mth.clamp(panel.height() * factor, 0.5f, 64f);
        panels.set(selected, panel.withGeometry(panel.x(), panel.y(), w, h));
        select(selected);
        fit();
        remember(before);
    }

    private void tiltSign(boolean up) {
        var before = draft();
        // Change the slope of the actual mount, keeping the print flush against it.
        int edge = up ? -1 : 1;
        int near = up ? baseThickness : topThickness;
        int far = up ? topThickness : baseThickness;
        // Alternate edges to keep the centre depth stable as the sign turns.
        int sum = near + far;
        if (near < 12 && (sum % 2 == 0 || sum == 1 || far == 0)) {
            setDepth(edge, near + 1);
        } else if (far > 0) {
            setDepth(-edge, far - 1);
        }
        updateButtons(null);
        fit();
        remember(before);
    }

    List<LcdPresets.Preset> builtInPresets() {
        if (selected >= 0 && StationSign.supports(selectedScreen())) {
            return LcdPresets.signPresets(selectedContent());
        }
        if (originalState.is(CTBlocks.STATION_SIGN.get())) {
            return LcdPresets.signPresets(StationSign.PANEL.content());
        }
        return LcdPresets.builtIns();
    }

    private EditBox field(int x, int y, int width, Component name, int limit) {
        EditBox field = new EditBox(font, x, y, width, 13, name);
        field.setMaxLength(limit);
        field.setResponder(value -> readFields());
        return addRenderableWidget(field);
    }

    private void select(int index) {
        selected = index;
        loading = true;
        boolean present = index >= 0;
        screenId.setVisible(present);
        for (EditBox value : values) value.setVisible(present);
        printed.visible = present;
        printed.setMessage(Component.translatable("create_train_controlling_systems.lcd.layout.printed",
                present && panels.get(index).printed() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF));
        if (present) {
            DisplayPanel panel = panels.get(index);
            screenId.setValue(panel.content().screen());
            float[] geometry = {panel.x(), panel.y(), panel.width(), panel.height(), panel.yaw(), panel.pitch(), panel.roll(),
                    panel.thickness(), panel.depth()};
            for (int i = 0; i < geometry.length; i++) values[i].setValue(Float.toString(geometry[i]));
        }
        loading = false;
        updateButtons(null);
    }

    private void updateButtons(Component error) {
        this.error = error;
        boolean editing = pendingRequest == 0;
        boolean valid = editing && error == null;
        for (int i = 0; i < tabs.size(); i++) {
            tabs.get(i).visible = i < panels.size();
            tabs.get(i).active = valid && i != selected;
        }
        add.active = valid && panels.size() < DisplayPanel.MAX_PANELS;
        remove.active = valid && selected >= 0;
        duplicate.active = valid && selected >= 0 && panels.size() < DisplayPanel.MAX_PANELS;
        align.active = valid && selected >= 0 && panels.size() > 1;
        undo.active = editing && !undoHistory.isEmpty();
        autoFrame.visible = frame != null;
        autoFrame.active = editing;
        apply.active = valid && !reopenRequired;
        presets.active = valid;
        serverDesigns.active = valid && selected >= 0;
        catalog.visible = selected >= 0;
        catalog.active = valid && selected >= 0;
        stationSettings.visible = selected >= 0 && net.createtraincontrol.lcd.ScreenSettings.STATION_BOARDS.contains(selectedContent().screen());
        stationSettings.active = valid && stationSettings.visible;
        stationSign.visible = selected >= 0 && StationSign.supports(selectedScreen());
        stationSign.active = valid && stationSign.visible;
        boardSign.visible = selected >= 0 && BoardSignScreen.supports(selectedContent().screen());
        boardSign.active = valid && boardSign.visible;
        routeSettings.visible = selected >= 0 && RouteSettingsScreen.supports(selectedContent().screen());
        routeSettings.active = valid && routeSettings.visible && minecraft.player.hasPermissions(2);
        cancel.active = editing;
        screenId.setEditable(editing);
        printed.active = valid && selected >= 0;
        for (EditBox value : values) value.setEditable(editing);
        topThicknessField.setEditable(editing);
        baseThicknessField.setEditable(editing);
        boolean showTools = stationSign.visible && panels.get(selected).printed();
        brightnessSlider.visible = !showTools;
        brightnessSlider.active = editing && !showTools;
        for (Button tool : signTools) {
            tool.visible = showTools;
            tool.active = valid && showTools;
        }
    }

    private void submit() {
        applyFailure = presetDataError(panels);
        if (applyFailure != null) return;
        if (++nextRequestId == 0) nextRequestId++;
        pendingRequest = nextRequestId;
        applyDeadline = Util.getMillis() + 15_000;
        finishDrag();
        updateButtons(null);
        PacketDistributor.sendToServer(SetLayoutPayload.create(pos, original, panels,
                originalBaseThickness, baseThickness, originalTopThickness, topThickness, originalMaterial, material,
                materialDesign == null ? null : materialDesign.item(), brightness, selected, frame, pendingRequest));
    }

    static void receive(SetLayoutResultPayload result) {
        if (!(Minecraft.getInstance().screen instanceof LcdScreen editor)
                || editor.pendingRequest != result.requestId() || !editor.pos.equals(result.pos())) return;
        editor.pendingRequest = 0;
        editor.applyFailure = result.failure().orElse(null);
        if (editor.applyFailure == null) editor.onClose();
        else {
            editor.reopenRequired = editor.applyFailure.getContents() instanceof TranslatableContents message
                    && message.getKey().equals("create_train_controlling_systems.lcd.layout_changed");
            editor.updateButtons(null);
        }
    }

    @Override
    public void tick() {
        if (pendingRequest == 0) return;
        if (minecraft.getConnection() != null && Util.getMillis() < applyDeadline) return;
        pendingRequest = 0;
        reopenRequired = true;
        applyFailure = label("apply_timeout");
        updateButtons(null);
    }

    LcdPresets.Preset snapshot(String name) {
        return new LcdPresets.Preset(name, topThickness, baseThickness, panels, materialDesign, frame);
    }

    String selectedScreen() {
        return selectedContent().screen();
    }

    BlockPos pos() {
        return pos;
    }

    DisplayContent selectedContent() {
        return panels.get(selected).content();
    }

    void useServerDesign(String id) {
        useScreen(id);
    }

    void useScreen(String id) {
        var before = draft();
        var panel = panels.get(selected);
        panels.set(selected, panel.withContent(StationSign.select(panel.content(), id)));
        remember(before);
    }

    void setStationTarget(StationTarget target) {
        var before = draft();
        var panel = panels.get(selected);
        var data = JsonParser.parseString(panel.content().data()).getAsJsonObject();
        var station = new JsonObject();
        station.addProperty("kind", target.kind());
        station.addProperty("value", target.value());
        station.addProperty("platform", target.platform());
        data.add("station", station);
        panels.set(selected, panel.withContent(new DisplayContent(panel.content().screen(), data.toString())));
        remember(before);
    }

    Component setSelectedData(String json) {
        var before = draft();
        var panel = panels.get(selected);
        var updated = panel.withContent(new DisplayContent(panel.content().screen(), json));
        var failure = presetDataError(List.of(updated));
        if (failure == null) panels.set(selected, updated);
        remember(before);
        return failure;
    }

    boolean hasDraftChanges() {
        return topThickness != originalTopThickness || baseThickness != originalBaseThickness || !panels.equals(original)
                || !Objects.equals(materialDesign, originalMaterialDesign) || brightness != originalBrightness
                || !Objects.equals(frame, originalFrame);
    }

    Component presetDataError(List<DisplayPanel> edited) {
        if (!minecraft.player.hasPermissions(2) && edited.stream().anyMatch(panel ->
                !panel.content().data().equals("{}") && !ScreenSettings.valid(panel.content()) && original.stream().noneMatch(existing ->
                        existing.content().data().equals(panel.content().data())))) {
            return LcdPresetScreen.label("data_permission");
        }
        return null;
    }

    void loadPreset(LcdPresets.Preset preset) {
        BlockState loadedMaterial = preset.material() == null ? AllBlocks.COPYCAT_BASE.getDefaultState()
                : preset.material().blockState();
        var before = draft();
        panels.clear();
        panels.addAll(preset.panels());
        topThickness = preset.top();
        baseThickness = preset.bottom();
        frame = preset.frame();
        materialDesign = preset.material();
        material = loadedMaterial;
        materialIcon = materialDesign == null ? ItemStack.EMPTY : new ItemStack(material.getBlock());
        selected = panels.isEmpty() ? -1 : 0;
        if (!reopenRequired) applyFailure = null;
        remember(before);
    }

    /** Turns the view; the angles are in radians, and (0, 0) looks at the front. */
    public void orbit(float yaw, float pitch) {
        viewYaw = yaw;
        viewPitch = Mth.clamp(pitch, -1.4f, 1.4f);
        fit();
    }

    private void addPanel() {
        finishDrag();
        var before = draft();
        panels.add(panels.isEmpty() ? DisplayPanel.DEFAULT
                : new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 12 + panels.size() * 5, 8, 7, 4, 0, 0, 0));
        select(panels.size() - 1);
        fit();
        remember(before);
    }

    private void removePanel() {
        finishDrag();
        var before = draft();
        panels.remove(selected);
        select(Math.min(selected, panels.size() - 1));
        fit();
        remember(before);
    }

    private void readFields() {
        if (loading || pendingRequest != 0) return;
        var before = draft();
        readValues();
        remember(before);
    }

    private void readValues() {
        if (!reopenRequired) applyFailure = null;
        try {
            int top = Integer.parseInt(topThicknessField.getValue());
            int bottom = Integer.parseInt(baseThicknessField.getValue());
            if (top < 0 || top > 12 || bottom < 0 || bottom > 12) throw new IllegalArgumentException();
            if (top == 0 && bottom == 0) {
                updateButtons(label("zero_mount_depth"));
                return;
            }
            topThickness = top;
            baseThickness = bottom;
        } catch (IllegalArgumentException exception) {
            updateButtons(label("invalid_base_thickness"));
            return;
        }
        if (selected < 0) {
            updateButtons(null);
            fit();
            return;
        }
        DisplayContent content;
        try {
            content = new DisplayContent(screenId.getValue(), panels.get(selected).content().data());
        } catch (IllegalArgumentException exception) {
            updateButtons(label("invalid_id"));
            return;
        }
        float thickness;
        float depth;
        try {
            thickness = number(7);
            depth = number(8);
            if (!(thickness >= 0 && thickness <= 16 && depth >= -16 && depth <= 16)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException exception) {
            updateButtons(label("invalid_panel_depth"));
            return;
        }
        try {
            panels.set(selected, new DisplayPanel(content, number(0), number(1), number(2), number(3),
                    number(4), number(5), number(6), thickness, depth, panels.get(selected).printed()));
            updateButtons(null);
            fit();
        } catch (IllegalArgumentException exception) {
            updateButtons(label("invalid_geometry"));
        }
    }

    private float number(int index) {
        return Float.parseFloat(values[index].getValue());
    }

    private Draft draft() {
        return new Draft(List.copyOf(panels), topThickness, baseThickness, material, materialDesign, selected, brightness, frame);
    }

    private void remember(Draft before) {
        if (before.equals(draft()) || before.equals(undoHistory.peekLast())) return;
        if (undoHistory.size() == 32) undoHistory.removeFirst();
        undoHistory.addLast(before);
        undo.active = pendingRequest == 0 && !undoHistory.isEmpty();
    }

    private void finishDrag() {
        if (dragStart != null) remember(dragStart);
        dragStart = null;
        drag = null;
        depthDrag = 0;
        frameStart = null;
    }

    /** Prints the selected display on the mount, or makes it an LCD display again. */
    private void togglePrinted() {
        if (selected < 0 || pendingRequest != 0) return;
        finishDrag();
        var before = draft();
        panels.set(selected, panels.get(selected).withPrinted(!panels.get(selected).printed()));
        select(selected);
        remember(before);
    }

    private void duplicatePanel() {
        if (selected < 0 || panels.size() >= DisplayPanel.MAX_PANELS) return;
        finishDrag();
        var before = draft();
        var source = panels.get(selected);
        float x = source.x() <= 46 ? source.x() + 2 : source.x() - 2;
        float y = source.y() >= -30 ? source.y() - 2 : source.y() + 2;
        panels.add(source.withGeometry(x, y, source.width(), source.height()));
        select(panels.size() - 1);
        fit();
        remember(before);
    }

    private void alignPanels() {
        if (selected < 0 || panels.size() < 2) return;
        finishDrag();
        var before = draft();
        var order = new ArrayList<Integer>();
        for (int i = 0; i < panels.size(); i++) order.add(i);
        order.sort(Comparator.comparingDouble(index -> panels.get(index).x()));
        float min = panels.get(order.getFirst()).x();
        float max = panels.get(order.getLast()).x();
        float y = panels.get(selected).y();
        for (int i = 0; i < order.size(); i++) {
            int index = order.get(i);
            var panel = panels.get(index);
            float x = Mth.clamp(min + (max - min) * i / (order.size() - 1), min, max);
            panels.set(index, panel.withGeometry(x, y, panel.width(), panel.height()));
        }
        select(selected);
        fit();
        remember(before);
    }

    private void undo() {
        if (pendingRequest != 0) return;
        finishDrag();
        if (undoHistory.isEmpty()) return;
        var before = undoHistory.removeLast();
        panels.clear();
        panels.addAll(before.panels());
        topThickness = before.top();
        baseThickness = before.bottom();
        material = before.material();
        materialDesign = before.materialDesign();
        materialIcon = materialDesign == null ? ItemStack.EMPTY : new ItemStack(material.getBlock());
        selected = before.selected();
        brightness = before.brightness();
        frame = before.frame();
        if (!reopenRequired) applyFailure = null;
        rebuildWidgets();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (hasControlDown() && pendingRequest == 0) {
            if (keyCode == GLFW.GLFW_KEY_D && error == null && selected >= 0 && panels.size() < DisplayPanel.MAX_PANELS) {
                duplicatePanel();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_Z && (drag != null || depthDrag != 0 || frameStart != null || !undoHistory.isEmpty())) {
                undo();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static final int[][] CORNERS = {{1, 1}, {-1, 1}, {-1, -1}, {1, -1}};
    private static final int[][] HANDLES = {{1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}, {1, 0}};

    private int centerX() {
        return (canvasLeft + canvasRight) / 2;
    }

    private int centerY() {
        return (44 + canvasBottom) / 2;
    }

    /** The display's own axes in the mount's frame, as the renderer turns them. */
    private Quaternionf axes(DisplayPanel panel) {
        return LcdRenderer.mountRotation(topThickness, baseThickness).mul(LcdRenderer.rotation(panel));
    }

    /** Centres the view on the mount and its displays as seen from the front, and collects the wall behind them. */
    private void fit() {
        mountBounds = bounds();
        var mount = mountBounds.clip(topThickness, baseThickness);
        // The mount's own x runs against the display x coordinate.
        float minX = 16 - mount.maxX();
        float maxX = 16 - mount.minX();
        float minY = mount.minY();
        float maxY = mount.maxY();
        for (DisplayPanel panel : panels) {
            var center = LcdRenderer.mountOrigin(panel, topThickness, baseThickness, LcdRenderer.rotation(panel));
            var across = axes(panel).transform(new Vector3f(panel.width() / 2 + LcdMountBounds.BEZEL, 0, 0));
            var along = axes(panel).transform(new Vector3f(0, panel.height() / 2 + LcdMountBounds.BEZEL, 0));
            var deep = axes(panel).transform(new Vector3f(0, 0, panel.thickness()));
            float x = Math.abs(across.x) + Math.abs(along.x) + Math.abs(deep.x);
            float y = Math.abs(across.y) + Math.abs(along.y) + Math.abs(deep.y);
            minX = Math.min(minX, center.x - x);
            maxX = Math.max(maxX, center.x + x);
            minY = Math.min(minY, center.y - y);
            maxY = Math.max(maxY, center.y + y);
        }
        pivot.set((minX + maxX) / 2, (minY + maxY) / 2, 16 - Math.max(topThickness, baseThickness));
        scale = Math.min((canvasRight - canvasLeft - 8) / Math.max(20, maxX - minX + 4),
                (canvasBottom - 50) / Math.max(20, maxY - minY + 4));
        collectWall(minX, maxX, minY, maxY);
        updateView();
    }

    /** The extent the mount is drawn with: the frame set by hand, or else the one that fits the displays. */
    private LcdMountBounds bounds() {
        return frame != null ? frame : LcdMountBounds.of(panels);
    }

    private void updateView() {
        float size = scale * zoom;
        // Screen y runs down and z toward the viewer; from the front the mount is seen along its own +z.
        view.identity().translate(centerX(), centerY(), 0).scale(size, -size, size)
                .rotateX(viewPitch).rotateY(viewYaw + Mth.PI).translate(-pivot.x, -pivot.y, -pivot.z);
    }

    /** The blocks one layer behind the mount, one block wider than the mount and its displays on every side. */
    private void collectWall(float minX, float maxX, float minY, float maxY) {
        int[] range = {Math.max(-4, Mth.floor(minX / 16) - 1), Math.min(4, Mth.floor(maxX / 16) + 1),
                Math.max(-3, Mth.floor(minY / 16) - 1), Math.min(3, Mth.floor(maxY / 16) + 1)};
        if (Arrays.equals(range, wallRange)) return;
        wallRange = range;
        var facing = LcdRenderer.facingRotation(originalState.getValue(LcdBlock.FACING));
        var blocks = new ArrayList<WallBlock>();
        for (int x = range[0]; x <= range[1]; x++) {
            for (int y = range[2]; y <= range[3]; y++) {
                var offset = facing.transform(new Vector3f(x, y, 1));
                var at = pos.offset(Math.round(offset.x), Math.round(offset.y), Math.round(offset.z));
                BlockState state = minecraft.level.getBlockState(at);
                // Fluids and blocks drawn only by a block entity renderer are left out.
                if (state.getRenderShape() != RenderShape.MODEL) continue;
                var model = minecraft.getBlockRenderer().getBlockModel(state);
                var data = model.getModelData(minecraft.level, at, state, minecraft.level.getModelData(at));
                var quads = new LinkedHashMap<RenderType, List<BakedQuad>>();
                for (RenderType layer : model.getRenderTypes(state, RandomSource.create(state.getSeed(at)), data)) {
                    var faces = new ArrayList<>(model.getQuads(state, null, RandomSource.create(state.getSeed(at)), data, layer));
                    for (Direction side : Direction.values()) {
                        faces.addAll(model.getQuads(state, side, RandomSource.create(state.getSeed(at)), data, layer));
                    }
                    quads.put(layer, faces);
                }
                blocks.add(new WallBlock(state, at, at.getX() - pos.getX(), at.getY() - pos.getY(), at.getZ() - pos.getZ(), quads));
            }
        }
        wall = List.copyOf(blocks);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(4, 4, width - 4, height - 4, METAL);
        graphics.renderOutline(4, 4, width - 8, height - 8, 0xffaab1b6);
        graphics.fill(8, 8, width - 8, 21, PANEL);
        graphics.fill(9, 10, 11, 19, BRASS);
        graphics.drawString(font, title, 15, 10, INK);
        graphics.fill(8, 24, 49, canvasBottom, PANEL);
        graphics.fill(canvasLeft, 24, canvasRight, canvasBottom, PANEL);
        graphics.fill(inspector - 3, 24, width - 8, canvasBottom, PANEL);
        graphics.enableScissor(canvasLeft + 1, 44, canvasRight - 1, canvasBottom - 1);
        drawCanvas(graphics);
        graphics.drawString(font, panels.size() + " / " + DisplayPanel.MAX_PANELS, canvasLeft + 4, canvasBottom - 11, MUTED);
        int hintWidth = canvasRight - canvasLeft - 44;
        graphics.drawWordWrap(font, label("view_hint"), canvasLeft + 40, canvasBottom - 2 - font.wordWrapHeight(label("view_hint"), hintWidth),
                hintWidth, MUTED);
        graphics.disableScissor();
        if (!materialIcon.isEmpty()) {
            int x = canvasRight - 20;
            graphics.renderItem(materialIcon, x, 25);
            if (mouseX >= x && mouseX < x + 16 && mouseY >= 25 && mouseY < 41) {
                graphics.renderTooltip(font, LcdPresetScreen.label("material", material.getBlock().getName()), mouseX, mouseY);
            }
        }

        graphics.drawString(font, label("top_thickness"), topThicknessField.getX(), topThicknessField.getY() - 9, MUTED);
        graphics.drawString(font, label("bottom_thickness"), baseThicknessField.getX(), baseThicknessField.getY() - 9, MUTED);
        if (selected >= 0) {
            graphics.drawString(font, Component.translatable("create_train_controlling_systems.lcd.screen_id"), inspector, 28, MUTED);
            for (int i = 0; i < FIELDS.length; i++) {
                graphics.drawString(font, label(FIELDS[i]), values[i].getX(), values[i].getY() - 9, MUTED);
            }
        }
        String previewError = selected < 0 ? null : ScreenClient.SCREENS.error(panels.get(selected).content(),
                StationDataClient.context(panels.get(selected).content()), panels.get(selected).width(), panels.get(selected).height());
        graphics.enableScissor(inspector, 189, width - 8, canvasBottom);
        if (error != null) graphics.drawWordWrap(font, error, inspector, 189, 119, 0xffffad8d);
        else if (previewError != null) graphics.drawWordWrap(font, Component.literal(previewError),
                inspector, 189, 119, 0xffffad8d);
        else graphics.drawWordWrap(font, label("units"), inspector, 189, 119, MUTED);
        graphics.disableScissor();
        int cost = Math.max(0, DisplayPanel.screens(panels) - includedDisplays) - Math.max(0, DisplayPanel.screens(original) - includedDisplays);
        if (applyFailure != null) {
            graphics.drawWordWrap(font, applyFailure, 10, height - 24, width - 145, 0xffffad8d);
        } else if (pendingRequest != 0) {
            graphics.drawString(font, label("applying"), 10, height - 18, INK);
        } else if (cost > 0 && !minecraft.player.getAbilities().instabuild) {
            graphics.drawString(font, Component.translatable("create_train_controlling_systems.lcd.layout.cost", cost), 10, height - 18, INK);
        }
    }

    /** The wall, the mount and the displays as real geometry with depth, then the selection marks on top. */
    private void drawCanvas(GuiGraphics graphics) {
        // The background has already written depth, and what is drawn after the scene must not be hidden by it.
        graphics.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        var pose = graphics.pose();
        pose.pushPose();
        pose.mulPose(view);
        pose.scale(16, 16, 16);
        pose.pushPose();
        // The wall and the mount model are in world axes; the displays are in the mount's own frame.
        pose.translate(0.5f, 0.5f, 0.5f);
        pose.mulPose(LcdRenderer.facingRotation(originalState.getValue(LcdBlock.FACING)).conjugate());
        pose.translate(-0.5f, -0.5f, -0.5f);
        for (WallBlock block : wall) {
            pose.pushPose();
            pose.translate(block.x(), block.y(), block.z());
            block.quads().forEach((layer, quads) -> {
                for (BakedQuad quad : quads) emit(graphics, quad, layer, block.state(), block.pos());
            });
            pose.popPose();
        }
        for (BakedQuad quad : mountQuads()) emit(graphics, quad, RenderType.solid(), material, pos);
        pose.popPose();
        LcdRenderer.renderPanels(panels, topThickness, baseThickness, brightness, true, LightTexture.FULL_BRIGHT,
                panel -> StationDataClient.context(panel.content()), pose, graphics.bufferSource());
        pose.popPose();
        graphics.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        int[] layers = LcdRenderer.layers(panels);
        for (int i = 0; i < panels.size(); i++) drawMarks(graphics, panels.get(i), i, layers[i]);
        if (mountSelected) drawMountMarks(graphics);
        if (panels.isEmpty()) graphics.drawCenteredString(font, label("empty"), centerX(), 48, INK);
    }

    private List<BakedQuad> mountQuads() {
        var state = originalState.setValue(LcdBlock.THICKNESS, baseThickness)
                .setValue(LcdBlock.TOP_THICKNESS, topThickness == baseThickness ? 0 : topThickness + 1);
        var model = minecraft.getBlockRenderer().getBlockModel(state);
        if (state != previewState || material != previewMaterial || !mountBounds.equals(previewBounds) || model != previewModel) {
            var data = ModelData.builder().with(CopycatModel.MATERIAL_PROPERTY, material)
                    .with(LcdBlockEntity.MOUNT_BOUNDS, mountBounds).build();
            var quads = new ArrayList<>(model.getQuads(state, null, RandomSource.create(state.getSeed(pos)), data, null));
            for (Direction side : Direction.values()) {
                quads.addAll(model.getQuads(state, side, RandomSource.create(state.getSeed(pos)), data, null));
            }
            mountQuads = List.copyOf(quads);
            previewState = state;
            previewMaterial = material;
            previewBounds = mountBounds;
            previewModel = model;
        }
        return mountQuads;
    }

    private void emit(GuiGraphics graphics, BakedQuad quad, RenderType layer, BlockState state, BlockPos at) {
        int tint = quad.isTinted() ? minecraft.getBlockColors().getColor(state, minecraft.level, at, quad.getTintIndex()) : -1;
        float shade = minecraft.level.getShade(quad.getDirection(), quad.isShade());
        graphics.bufferSource().getBuffer(layer).putBulkData(graphics.pose().last(), quad, shade * (tint >> 16 & 255) / 255f,
                shade * (tint >> 8 & 255) / 255f, shade * (tint & 255) / 255f, 1, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
    }

    /** A point of a display on the screen, given along the display's own axes in sixteenths from its centre. */
    private Vector3f onScreen(DisplayPanel panel, int layer, float x, float y) {
        return view.transformPosition(axes(panel).transform(new Vector3f(x, y, 0))
                .add(LcdRenderer.mountOrigin(panel, topThickness, baseThickness, LcdRenderer.rotation(panel), layer)));
    }

    private boolean facesViewer(DisplayPanel panel) {
        return view.transformDirection(axes(panel).transform(new Vector3f(0, 0, -1))).z > 0;
    }

    /** The letter of a display and, on the selected one, its outline and the eight handles that resize it. */
    private void drawMarks(GuiGraphics graphics, DisplayPanel panel, int index, int layer) {
        if (!facesViewer(panel)) return;
        float halfWidth = panel.width() / 2;
        float halfHeight = panel.height() / 2;
        // The display's own +x is the viewer's left from the front.
        var corner = onScreen(panel, layer, halfWidth, halfHeight);
        graphics.drawString(font, Character.toString('A' + index), Math.round(corner.x) + 6, Math.round(corner.y) + 5,
                index == selected ? CYAN : INK);
        // One set of handles at a time: a display as tall as the mount has its handles on the mount's edges.
        if (index != selected || mountSelected) return;
        for (int i = 0; i < 4; i++) {
            line(graphics, onScreen(panel, layer, CORNERS[i][0] * halfWidth, CORNERS[i][1] * halfHeight),
                    onScreen(panel, layer, CORNERS[(i + 1) % 4][0] * halfWidth, CORNERS[(i + 1) % 4][1] * halfHeight));
        }
        for (int[] handle : HANDLES) grip(graphics, onScreen(panel, layer, handle[0] * halfWidth, handle[1] * halfHeight), CYAN);
    }

    /** The outline of the selected mount, the eight handles of its extent and the two of its upper and lower depth. */
    private void drawMountMarks(GuiGraphics graphics) {
        var corners = mountCorners();
        for (int i = 0; i < 4; i++) {
            line(graphics, corners[i], corners[(i + 1) % 4]);
            // An edge to a back corner behind the front face is hidden by the mount itself.
            if (!inside(corners[i + 4].x, corners[i + 4].y, corners[0], corners[1], corners[2], corners[3])) {
                line(graphics, corners[i], corners[i + 4]);
            }
        }
        for (int[] handle : HANDLES) grip(graphics, frameHandle(handle[0], handle[1]), CYAN);
        grip(graphics, mountHandle(1), BRASS);
        grip(graphics, mountHandle(-1), BRASS);
    }

    private void line(GuiGraphics graphics, Vector3f from, Vector3f to) {
        graphics.pose().pushPose();
        graphics.pose().translate(from.x, from.y, 0);
        graphics.pose().mulPose(com.mojang.math.Axis.ZP.rotation((float) Math.atan2(to.y - from.y, to.x - from.x)));
        graphics.pose().scale((float) Math.hypot(to.x - from.x, to.y - from.y), 1, 1);
        graphics.fill(0, 0, 1, 1, CYAN);
        graphics.pose().popPose();
    }

    private void grip(GuiGraphics graphics, Vector3f point, int color) {
        int x = Math.round(point.x);
        int y = Math.round(point.y);
        graphics.fill(x - 3, y - 3, x + 4, y + 4, PANEL);
        graphics.fill(x - 2, y - 2, x + 3, y + 3, color);
    }

    private static boolean near(Vector3f point, double mouseX, double mouseY) {
        return Math.abs(mouseX - point.x) <= 4 && Math.abs(mouseY - point.y) <= 4;
    }

    /** Whether the pointer is inside a convex outline on the screen: it is then on the same side of every edge. */
    private static boolean inside(double x, double y, Vector3f... outline) {
        boolean left = false;
        boolean right = false;
        for (int i = 0; i < outline.length; i++) {
            var from = outline[i];
            var to = outline[(i + 1) % outline.length];
            double side = (to.x - from.x) * (y - from.y) - (to.y - from.y) * (x - from.x);
            left |= side > 0;
            right |= side < 0;
        }
        return !(left && right);
    }

    /**
     * The corners of the mount on the screen: four of its front, then the four of its back behind them. Each four run
     * around the face from the lower corner with the smaller x in the mount's own frame.
     */
    private Vector3f[] mountCorners() {
        var mount = mountBounds.clip(topThickness, baseThickness);
        float low = 16 - mount.maxX();
        float high = 16 - mount.minX();
        float[][] at = {{low, mount.minY()}, {high, mount.minY()}, {high, mount.maxY()}, {low, mount.maxY()}};
        var corners = new Vector3f[8];
        for (int i = 0; i < 4; i++) {
            corners[i] = view.transformPosition(new Vector3f(at[i][0], at[i][1], LcdBlock.frontZ(at[i][1], topThickness, baseThickness)));
            corners[i + 4] = view.transformPosition(new Vector3f(at[i][0], at[i][1], 16));
        }
        return corners;
    }

    /**
     * Where a depth handle of the mount is on the screen: 1 for its upper front edge, -1 for the lower one. It sits a
     * quarter along the edge; the middle of the edge holds the handle that moves the edge itself.
     */
    public Vector3f mountHandle(int edge) {
        var corners = mountCorners();
        return edge > 0 ? corners[3].lerp(corners[2], 0.25f) : corners[0].lerp(corners[1], 0.25f);
    }

    /**
     * Where a handle of the mount's extent is on the screen, at (x, y), each -1, 0 or 1 in the mount's own frame. The
     * mount's own +x is at the viewer's left from the front.
     */
    public Vector3f frameHandle(int x, int y) {
        var corners = mountCorners();
        return corners[0].lerp(corners[1], (x + 1) / 2f).lerp(corners[3].lerp(corners[2], (x + 1) / 2f), (y + 1) / 2f);
    }

    /** The direction in which the mount grows deeper, as the view shows it. */
    private Vector3f depthAxis() {
        return view.transformDirection(new Vector3f(0, 0, -1));
    }

    private void setDepth(int edge, int depth) {
        // A mount needs depth at one of its edges.
        if (depth == 0 && (edge > 0 ? baseThickness : topThickness) == 0) depth = 1;
        if (edge > 0) topThickness = depth;
        else baseThickness = depth;
        loading = true;
        topThicknessField.setValue(Integer.toString(topThickness));
        baseThicknessField.setValue(Integer.toString(baseThickness));
        loading = false;
    }

    /** Where a handle of the selected display is on the screen; the client check drags it with the real mouse handlers. */
    public Vector3f handle(int x, int y) {
        DisplayPanel panel = panels.get(selected);
        return onScreen(panel, LcdRenderer.layers(panels)[selected], x * panel.width() / 2, y * panel.height() / 2);
    }

    /** The displays as edited so far. */
    public List<DisplayPanel> panels() {
        return List.copyOf(panels);
    }

    private boolean inCanvas(double mouseX, double mouseY) {
        return mouseX >= canvasLeft && mouseX < canvasRight && mouseY >= 44 && mouseY < canvasBottom;
    }

    /** The straight line behind the pointer in the mount's own frame: a point on it and its direction away from the viewer. */
    private Vector3f[] ray(double mouseX, double mouseY) {
        var inverse = view.invert(new Matrix4f());
        return new Vector3f[] {inverse.transformPosition(new Vector3f((float) mouseX, (float) mouseY, 0)),
                inverse.transformDirection(new Vector3f(0, 0, -1)).normalize()};
    }

    private void beginDrag(int index, int handleX, int handleY, double mouseX, double mouseY) {
        var ray = ray(mouseX, mouseY);
        drag = LcdDrag.begin(panels.get(index), topThickness, baseThickness, LcdRenderer.layers(panels)[index], handleX, handleY,
                ray[0], ray[1]);
        if (drag != null) dragStart = draft();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (pendingRequest != 0 || !inCanvas(mouseX, mouseY)) return false;
        if (button == 1) {
            orbiting = true;
            return true;
        }
        if (button != 0 || error != null) return false;
        int[] layers = LcdRenderer.layers(panels);
        if (mountSelected) {
            for (int edge = 1; edge >= -1; edge -= 2) {
                if (near(mountHandle(edge), mouseX, mouseY)) {
                    // From the front the depth runs toward the viewer and cannot be followed, so the view turns first.
                    if (Float.isNaN(LcdDrag.along(depthAxis(), 0, 0))) orbit(0.6f, -0.3f);
                    var mount = mountBounds.clip(topThickness, baseThickness);
                    depthDrag = edge;
                    depthStart = edge > 0 ? topThickness : baseThickness;
                    // The depths are those at y = 13 and y = 3; an edge further out moves further for the same step.
                    depthGain = Math.max(0.5f, edge > 0 ? (mount.maxY() - 3) / 10 : (13 - mount.minY()) / 10);
                    grabX = mouseX;
                    grabY = mouseY;
                    dragStart = draft();
                    return true;
                }
            }
            for (int[] handle : HANDLES) {
                if (near(frameHandle(handle[0], handle[1]), mouseX, mouseY)) {
                    frameStart = mountBounds.clip(topThickness, baseThickness);
                    frameHandleX = handle[0];
                    frameHandleY = handle[1];
                    grabX = mouseX;
                    grabY = mouseY;
                    dragStart = draft();
                    return true;
                }
            }
        } else if (selected >= 0 && facesViewer(panels.get(selected))) {
            DisplayPanel panel = panels.get(selected);
            for (int[] handle : HANDLES) {
                if (near(onScreen(panel, layers[selected], handle[0] * panel.width() / 2, handle[1] * panel.height() / 2), mouseX, mouseY)) {
                    beginDrag(selected, handle[0], handle[1], mouseX, mouseY);
                    return true;
                }
            }
        }
        int hit = -1;
        float nearest = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < panels.size(); i++) {
            DisplayPanel panel = panels.get(i);
            if (!facesViewer(panel)) continue;
            var outline = new Vector3f[4];
            for (int corner = 0; corner < 4; corner++) {
                outline[corner] = onScreen(panel, layers[i], CORNERS[corner][0] * panel.width() / 2, CORNERS[corner][1] * panel.height() / 2);
            }
            // The display nearest the viewer wins.
            float depth = onScreen(panel, layers[i], 0, 0).z;
            if (inside(mouseX, mouseY, outline) && depth > nearest) {
                hit = i;
                nearest = depth;
            }
        }
        if (hit >= 0) {
            mountSelected = false;
            select(hit);
            beginDrag(hit, 0, 0, mouseX, mouseY);
            return true;
        }
        // The mount's front and its four sides; a display in front of it was taken above.
        var mount = mountCorners();
        mountSelected = inside(mouseX, mouseY, mount[0], mount[1], mount[2], mount[3])
                || inside(mouseX, mouseY, mount[3], mount[2], mount[6], mount[7]) || inside(mouseX, mouseY, mount[0], mount[1], mount[5], mount[4])
                || inside(mouseX, mouseY, mount[0], mount[3], mount[7], mount[4]) || inside(mouseX, mouseY, mount[1], mount[2], mount[6], mount[5]);
        return mountSelected;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (button == 1 && orbiting) {
            viewYaw += (float) deltaX * 0.01f;
            viewPitch = Mth.clamp(viewPitch + (float) deltaY * 0.01f, -1.4f, 1.4f);
            updateView();
            return true;
        }
        if (button == 0 && depthDrag != 0) {
            float moved = LcdDrag.along(depthAxis(), mouseX - grabX, mouseY - grabY);
            if (!Float.isNaN(moved)) setDepth(depthDrag, Mth.clamp(depthStart + Math.round(moved / depthGain), 0, 12));
            return true;
        }
        if (button == 0 && frameStart != null) {
            // An edge is followed along the mount's own x and up its front, which leans when the two depths differ.
            var up = view.transformDirection(new Vector3f(0, 1, (baseThickness - topThickness) / 10f));
            var moved = frameStart.drag(frameHandleX, frameHandleY,
                    LcdDrag.along(view.transformDirection(new Vector3f(1, 0, 0)), mouseX - grabX, mouseY - grabY),
                    LcdDrag.along(up, mouseX - grabX, mouseY - grabY), hasShiftDown() ? 0.5f : 1).clip(topThickness, baseThickness);
            if (moved.valid() && !moved.equals(mountBounds)) {
                frame = moved;
                mountBounds = moved;
                autoFrame.visible = true;
            }
            return true;
        }
        if (button != 0 || drag == null) return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
        var ray = ray(mouseX, mouseY);
        var moved = drag.to(ray[0], ray[1], hasShiftDown() ? 0.5f : 1);
        if (!moved.equals(panels.get(selected))) {
            panels.set(selected, moved);
            mountBounds = bounds();
            select(selected);
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 1 && orbiting) {
            orbiting = false;
            return true;
        }
        if (button == 0 && (drag != null || depthDrag != 0 || frameStart != null)) {
            finishDrag();
            // Only the wall follows the drag: centring again would move the scene under the pointer. The front button centres.
            var center = new Vector3f(pivot);
            float size = scale;
            fit();
            pivot.set(center);
            scale = size;
            updateView();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!inCanvas(mouseX, mouseY)) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        zoom = Mth.clamp(zoom * (float) Math.pow(1.15, scrollY), 0.4f, 6);
        updateView();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return pendingRequest == 0;
    }
}
