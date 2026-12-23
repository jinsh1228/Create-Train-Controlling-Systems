package net.createtraincontrol.displayboard;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

/**
 * Apps and desktop layout of the control computer. Rectangles are normalized screen coordinates
 * measured from the top-left corner: {left, top, right, bottom}.
 */
public final class ComputerApp {
    /** The desktop and the start button. */
    public static final ComputerApp HOME = new ComputerApp("home", null, null);
    public static final ComputerApp IMAGE = new ComputerApp("image", null, null);
    public static final ComputerApp VIDEO = new ComputerApp("video", null, null);
    private static final List<ComputerApp> BUILT_IN = List.of(IMAGE, VIDEO);
    private static final List<ComputerApp> ADDONS = new ArrayList<>();
    /** Keys of the apps that boards of Frontier Science 0.23.5 and earlier saved by their number. */
    private static final List<String> LEGACY = List.of("home", "rail_monitor", "rail_control", "ship", "accelerator", "image", "video",
        "shinebench", "app_library");
    private static ComputerApp[] values;

    /** Height of the taskbar along the bottom edge. */
    public static final float TASKBAR = .09f;
    /** Height of the title bar of an open app window. */
    public static final float TITLE = .07f;
    /** Scale of the app content inside the maximized window. */
    public static final float VIEW_SCALE = 1 - TASKBAR - TITLE;
    public static final float VIEW_LEFT = (1 - VIEW_SCALE) / 2;
    /** Distance from the top of the screen to the top of the app content. */
    public static final float VIEW_TOP = TITLE;
    /** Distance from the bottom of the screen to the bottom of the app content. */
    public static final float VIEW_BOTTOM = TASKBAR;

    private static final float CELL_HEIGHT = .19f;
    private static final float CELL_TOP = .025f;
    private final String key;
    private final ResourceLocation id;
    private final Component title;

    private ComputerApp(String key, ResourceLocation id, Component title) {
        this.key = key;
        this.id = id;
        this.title = title;
    }

    /**
     * Adds a desktop app. These follow the start button in the order they were added, before the image and video apps.
     * Use {@link net.createtraincontrol.computer.DesktopApps#register}.
     */
    public static synchronized ComputerApp register(ResourceLocation id, Component title) {
        if (values != null) {
            throw new IllegalStateException("Desktop apps must be added during mod construction: " + id);
        }
        if (ADDONS.stream().anyMatch(app -> app.id.equals(id))) {
            throw new IllegalArgumentException("Duplicate desktop app: " + id);
        }
        if (ADDONS.size() + BUILT_IN.size() + 1 > 31) {
            throw new IllegalStateException("Too many desktop apps");
        }
        var app = new ComputerApp(id.toString(), id, java.util.Objects.requireNonNull(title));
        ADDONS.add(app);
        return app;
    }

    /** The start button, the added apps and the media apps, in desktop order. */
    public static synchronized ComputerApp[] values() {
        if (values == null) {
            var all = new ArrayList<ComputerApp>();
            all.add(HOME);
            all.addAll(ADDONS);
            all.addAll(BUILT_IN);
            values = all.toArray(ComputerApp[]::new);
        }
        return values.clone();
    }

    public static int taskbarSlots() {
        return values().length;
    }

    public int ordinal() {
        var apps = values();
        for (int i = 0; i < apps.length; i++) {
            if (apps[i] == this) {
                return i;
            }
        }
        throw new IllegalStateException();
    }

    /** The ID of an added app, null for the media apps. */
    public ResourceLocation id() {
        return id;
    }

    /** The saved name: a key such as {@code image}, or the ID of an added app. */
    public String key() {
        return key;
    }

    /** The app with this saved name. A bare name also finds the added app with that path, as old boards saved rail apps. */
    public static ComputerApp byKey(String saved) {
        var id = saved.contains(":") ? ResourceLocation.tryParse(saved) : null;
        String key = id == null ? saved : net.createtraincontrol.registry.LegacyIds.current(id).toString();
        for (var app : values()) {
            if (app.key.equals(key)) {
                return app;
            }
        }
        for (var app : ADDONS) {
            if (app.id.getPath().equals(key)) {
                return app;
            }
        }
        return HOME;
    }

    /** An app from the number that boards of Frontier Science 0.23.5 and earlier saved. */
    public static ComputerApp legacy(int ordinal) {
        return ordinal >= 0 && ordinal < LEGACY.size() ? byKey(LEGACY.get(ordinal)) : HOME;
    }

    public int mask() {
        return 1 << ordinal();
    }

    /** Desktop icon cell, filled top to bottom and then in the next column. HOME has no desktop icon. */
    public float[] desktopCell(int width, int height) {
        int rows = Math.max(1, (int) ((1 - TASKBAR - CELL_TOP) / CELL_HEIGHT));
        int index = ordinal() - 1;
        int columns = Math.ceilDiv(values().length - 1, rows);
        float cellWidth = Math.min(.32f * height / width, .85f / columns);
        float gap = cellWidth * .035f;
        float left = gap + index / rows * (cellWidth + gap);
        float top = CELL_TOP + index % rows * CELL_HEIGHT;
        return new float[] {left, top, left + cellWidth, top + CELL_HEIGHT - .01f};
    }

    /** Rightmost edge of the desktop icons, as a fraction of the screen width. */
    public static float desktopRight(int width, int height) {
        float right = 0;
        for (var app : values()) {
            if (app != HOME) {
                right = Math.max(right, app.desktopCell(width, height)[2]);
            }
        }
        return right;
    }

    /**
     * Controls of the image and video apps in content coordinates from the top-left of the app area.
     * Sizes take the content size in blocks so buttons stay square.
     */
    public enum MediaControl {
        ADDRESS, CLEAR, PLAY, RESTART;

        private static final float BAR = .1f, MARGIN = .02f;

        public float[] rect(float width, float height, boolean video) {
            float button = (BAR - .03f) * height / width * 1.5f;
            float side = MARGIN * height / width;
            return switch (this) {
                case ADDRESS -> new float[] {side, .015f, 1 - side * 2 - button, BAR - .015f};
                case CLEAR -> new float[] {1 - side - button, .015f, 1 - side, BAR - .015f};
                case PLAY -> new float[] {side, 1 - BAR + .015f, side + button, 1 - .015f};
                case RESTART -> new float[] {side * 2 + button, 1 - BAR + .015f, side * 2 + button * 2, 1 - .015f};
            };
        }

        /** The picture area between the address bar and, for video, the control bar. */
        public static float[] picture(boolean video) {
            return new float[] {MARGIN, BAR + .01f, 1 - MARGIN, video ? 1 - BAR - .01f : 1 - MARGIN};
        }

        public static MediaControl at(double x, double y, float width, float height, boolean video) {
            for (var control : values()) {
                if ((video || control == ADDRESS || control == CLEAR) && inside(control.rect(width, height, video), x, y)) {
                    return control;
                }
            }
            return null;
        }
    }

    /** Taskbar button. HOME is the start button at the left of the centered group. */
    public float[] taskbarSlot(int width, int height) {
        float slot = Math.min(1.12f * TASKBAR * height / width, .82f / taskbarSlots());
        float left = .5f - slot * taskbarSlots() / 2 + ordinal() * slot;
        return new float[] {left, 1 - TASKBAR, left + slot, 1};
    }

    /** Start menu entries: desktop, all apps, running apps, system information, shutdown, restart. */
    public static final int START_ENTRIES = 6;
    /** Rows on a start menu page. */
    public static final int PAGE_ROWS = 10;

    public static float[] startMenu(int width, int height) {
        float left = HOME.taskbarSlot(width, height)[0];
        float menuWidth = Math.min(.44f, 1.02f * height / width);
        left = Math.clamp(left, .02f, .98f - menuWidth);
        float bottom = 1 - TASKBAR - .009f;
        return new float[] {left, bottom - .02f - START_ENTRIES * .092f, left + menuWidth, bottom};
    }

    public static float[] startMenuEntry(int width, int height, int index) {
        var menu = startMenu(width, height);
        float top = menu[1] + .018f + index * .092f, inset = (menu[2] - menu[0]) * .055f;
        return new float[] {menu[0] + inset, top, menu[2] - inset, top + .079f};
    }

    /** The panel of a start menu page, above the taskbar. */
    public static float[] startPage(int width, int height) {
        float pageWidth = Math.min(.9f, 1.9f * height / width);
        float left = .5f - pageWidth / 2;
        return new float[] {left, .03f, left + pageWidth, 1 - TASKBAR - .015f};
    }

    private static float rowHeight(float[] page) {
        return (page[3] - page[1] - .2f) / PAGE_ROWS;
    }

    /** A row of a page: the title takes the top .1, the back and action buttons the bottom .1. */
    public static float[] startPageRow(int width, int height, int index) {
        var page = startPage(width, height);
        float inset = (page[2] - page[0]) * .04f, row = rowHeight(page), top = page[1] + .1f + index * row;
        return new float[] {page[0] + inset, top, page[2] - inset, top + row};
    }

    public static float[] startPageButton(int width, int height, int index) {
        var row = startPageRow(width, height, index);
        float button = (row[2] - row[0]) * .22f, gap = (row[3] - row[1]) * .12f;
        return new float[] {row[2] - button, row[1] + gap, row[2], row[3] - gap};
    }

    public static float[] startPageBack(int width, int height) {
        var page = startPage(width, height);
        float inset = (page[2] - page[0]) * .04f, button = (page[2] - page[0]) * .22f;
        return new float[] {page[0] + inset, page[3] - .085f, page[0] + inset + button, page[3] - .018f};
    }

    /** The shutdown or restart button of a confirmation page. */
    public static float[] startPageAction(int width, int height) {
        var page = startPage(width, height);
        float inset = (page[2] - page[0]) * .04f, button = (page[2] - page[0]) * .3f;
        return new float[] {page[2] - inset - button, page[3] - .085f, page[2] - inset, page[3] - .018f};
    }

    public static float[] closeButton(int width, int height) {
        return titleButton(0, width, height);
    }

    /** Title bar button, counted from the right edge: 0 close, 1 maximize, 2 minimize. */
    public static float[] titleButton(int index, int width, int height) {
        float button = 1.45f * TITLE * height / width;
        return new float[] {1 - (index + 1) * button, 0, 1 - index * button, TITLE};
    }

    /** True for the title bar and taskbar of an open app window. */
    public static boolean chrome(double x, double y) {
        return x >= 0 && x < 1 && (y >= 0 && y < TITLE || y >= 1 - TASKBAR && y < 1);
    }

    /**
     * Returns the app opened by a click, HOME for the minimize and close buttons,
     * or null when the click does not change the screen.
     */
    public static ComputerApp target(double x, double y, int width, int height, boolean home) {
        for (var app : values()) {
            if (app != HOME && inside(app.taskbarSlot(width, height), x, y)) {
                return app;
            }
        }
        if (home) {
            for (var app : values()) {
                if (app != HOME && inside(app.desktopCell(width, height), x, y)) {
                    return app;
                }
            }
            return null;
        }
        return inside(titleButton(0, width, height), x, y) || inside(titleButton(2, width, height), x, y) ? HOME : null;
    }

    public static boolean inside(float[] rect, double x, double y) {
        return x >= rect[0] && x < rect[2] && y >= rect[1] && y < rect[3];
    }

    public static double centerX(float[] rect) {
        return (rect[0] + rect[2]) / 2.0;
    }

    public static double centerY(float[] rect) {
        return (rect[1] + rect[3]) / 2.0;
    }

    public static ComputerApp fromId(int id) {
        var apps = values();
        return id >= 0 && id < apps.length ? apps[id] : HOME;
    }

    public static MutableComponent label(String key, Object... args) {
        return Component.translatable("machine.create_real_trains.computer." + key, args);
    }

    public MutableComponent title() {
        return title != null ? title.copy() : label(key);
    }

    @Override
    public String toString() {
        return key;
    }
}
