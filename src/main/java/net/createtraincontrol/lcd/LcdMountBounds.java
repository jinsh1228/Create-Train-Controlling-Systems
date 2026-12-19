package net.createtraincontrol.lcd;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * The extent of the mount on its front in sixteenths of a block: x as the displays count it, y upward. The front lies on
 * the plane through the mount's depths at y = 3 and y = 13 whatever this extent is, so changing it never moves a display.
 */
public record LcdMountBounds(float minX, float maxX, float minY, float maxY) {
    public static final float BEZEL = 0.5f;
    public static final LcdMountBounds DEFAULT = new LcdMountBounds(0, 16, 3, 13);
    private static final float MARGIN = 0.5f;
    // Every extent of() can return lies inside these limits, so a drag can start from an automatic extent.
    private static final float MIN = -96;
    private static final float MAX = 112;
    private static final float MIN_SIZE = 0.5f;

    public static LcdMountBounds of(List<DisplayPanel> panels) {
        float minX = DEFAULT.minX;
        float maxX = DEFAULT.maxX;
        float minY = DEFAULT.minY;
        float maxY = DEFAULT.maxY;
        for (DisplayPanel panel : panels) {
            var rotation = new Quaternionf().rotationYXZ((float) Math.toRadians(panel.yaw()),
                    (float) Math.toRadians(panel.pitch()), (float) Math.toRadians(panel.roll()));
            var right = rotation.transform(new Vector3f(panel.width() / 2 + BEZEL, 0, 0));
            var up = rotation.transform(new Vector3f(0, panel.height() / 2 + BEZEL, 0));
            float extent = Math.abs(right.x) + Math.abs(up.x);
            float rear = rotation.transform(new Vector3f(0, 0, panel.thickness())).x;
            minX = Math.min(minX, panel.x() - extent - Math.max(0, rear) - MARGIN);
            maxX = Math.max(maxX, panel.x() + extent - Math.min(0, rear) + MARGIN);
            // The mount reaches behind all of every display, so none sticks out of it as a thin sheet. A printed display
            // is drawn on the mount and gets a margin; an LCD display's bezel is its edge.
            float vertical = Math.abs(right.y) + Math.abs(up.y) + (panel.printed() ? MARGIN : 0);
            minY = Math.max(MIN, Math.min(minY, panel.y() - vertical));
            maxY = Math.min(MAX, Math.max(maxY, panel.y() + vertical));
        }
        return new LcdMountBounds(minX, maxX, minY, maxY);
    }

    /** Whether a player may set this extent by hand. NaN fails every comparison here. */
    public boolean valid() {
        return minX >= MIN && maxX <= MAX && minY >= MIN && maxY <= MAX && maxX - minX >= MIN_SIZE && maxY - minY >= MIN_SIZE;
    }

    /**
     * This extent after one of its handles was dragged. The handle is at (handleX, handleY), each -1, 0 or 1 in the
     * mount's own frame, whose x runs against the display x coordinate. It was carried {@code dx} sixteenths along the
     * mount's own x and {@code dy} up the front; NaN leaves that direction as it was. The dragged edges snap to
     * {@code step} and stay MIN_SIZE away from the opposite edge.
     */
    public LcdMountBounds drag(int handleX, int handleY, float dx, float dy, float step) {
        float minX = this.minX;
        float maxX = this.maxX;
        float minY = this.minY;
        float maxY = this.maxY;
        if (!Float.isNaN(dx)) {
            if (handleX > 0) {
                minX = Math.clamp(snap(minX - dx, step), MIN, maxX - MIN_SIZE);
            } else if (handleX < 0) {
                maxX = Math.clamp(snap(maxX - dx, step), minX + MIN_SIZE, MAX);
            }
        }
        if (!Float.isNaN(dy)) {
            if (handleY > 0) {
                maxY = Math.clamp(snap(maxY + dy, step), minY + MIN_SIZE, MAX);
            } else if (handleY < 0) {
                minY = Math.clamp(snap(minY + dy, step), MIN, maxY - MIN_SIZE);
            }
        }
        return new LcdMountBounds(minX, maxX, minY, maxY);
    }

    /**
     * The part of this extent where the mount has depth. A sloped front meets the wall where its depth reaches zero, and
     * the mount ends there. {@code top} and {@code bottom} are the depths at y = 13 and y = 3.
     */
    public LcdMountBounds clip(float top, float bottom) {
        if (top == bottom) {
            return this;
        }
        float wall = 3 + 10 * bottom / (bottom - top);
        return top > bottom ? new LcdMountBounds(minX, maxX, Math.min(Math.max(minY, wall), maxY), maxY)
                : new LcdMountBounds(minX, maxX, minY, Math.max(Math.min(maxY, wall), minY));
    }

    private static float snap(float value, float step) {
        return Math.round(value / step) * step;
    }
}
