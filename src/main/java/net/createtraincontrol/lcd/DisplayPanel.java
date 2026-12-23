package net.createtraincontrol.lcd;

import net.createtraincontrol.screen.DisplayContent;

import java.util.List;
import java.util.Objects;

/**
 * One display on an LCD mount. A printed display is the screen's content printed on the mount itself: it has no
 * backlight, glass or bezel, is lit by the world, needs no power and costs no LCD display item.
 */
public record DisplayPanel(DisplayContent content, float x, float y, float width, float height,
                           float yaw, float pitch, float roll, float thickness, float depth, boolean printed) {
    public static final int MAX_PANELS = 8;
    public static final DisplayContent DEFAULT_CONTENT = new DisplayContent("create_train_controlling_systems:welcome", "{}");
    public static final DisplayPanel DEFAULT = new DisplayPanel(DEFAULT_CONTENT, 8, 8, 14, 7, 0, 0, 0);

    public DisplayPanel {
        Objects.requireNonNull(content);
        if (!between(x, -32, 48) || !between(y, -32, 48)
                || !between(width, 0.5f, 64) || !between(height, 0.5f, 64)
                || !between(yaw, -180, 180) || !between(pitch, -180, 180) || !between(roll, -180, 180)
                || !between(thickness, 0, 16) || !between(depth, -16, 16)) {
            throw new IllegalArgumentException("Display geometry is out of range");
        }
    }

    public DisplayPanel(DisplayContent content, float x, float y, float width, float height,
                        float yaw, float pitch, float roll, float thickness, float depth) {
        this(content, x, y, width, height, yaw, pitch, roll, thickness, depth, false);
    }

    public DisplayPanel(DisplayContent content, float x, float y, float width, float height,
                        float yaw, float pitch, float roll) {
        this(content, x, y, width, height, yaw, pitch, roll, 0, 0);
    }

    private static boolean between(float value, float min, float max) {
        return value >= min && value <= max;
    }

    public DisplayPanel withContent(DisplayContent content) {
        return new DisplayPanel(content, x, y, width, height, yaw, pitch, roll, thickness, depth, printed);
    }

    public DisplayPanel withPrinted(boolean printed) {
        return new DisplayPanel(content, x, y, width, height, yaw, pitch, roll, thickness, depth, printed);
    }

    /** The same display moved and resized; what it shows and whether it is printed stay. */
    public DisplayPanel withGeometry(float x, float y, float width, float height) {
        return new DisplayPanel(content, x, y, width, height, yaw, pitch, roll, thickness, depth, printed);
    }

    /** How many of the displays are LCD displays, which each take an LCD display item; printed ones take none. */
    public static int screens(List<DisplayPanel> panels) {
        return (int) panels.stream().filter(panel -> !panel.printed()).count();
    }
}
