package net.createtraincontrol.lcd.client;

import net.createtraincontrol.lcd.DisplayPanel;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One mouse drag of a display in the designer. The pointer is followed on the display's plane as it was when the drag
 * began: a display that is turned moves in depth as its size changes, so its current plane would feed back on the drag.
 * Points and rays are in the mount's own frame in sixteenths of a block, as LcdRenderer.mountOrigin returns them.
 */
public final class LcdDrag {
    private final DisplayPanel start;
    private final Vector3f center;
    private final Quaternionf rotation;
    private final int handleX;
    private final int handleY;
    private final Vector3f grab;

    private LcdDrag(DisplayPanel start, Vector3f center, Quaternionf rotation, int handleX, int handleY, Vector3f grab) {
        this.start = start;
        this.center = center;
        this.rotation = rotation;
        this.handleX = handleX;
        this.handleY = handleY;
        this.grab = grab;
    }

    /**
     * Starts dragging the handle at (handleX, handleY), each -1, 0 or 1 along the display's own axes; (0, 0) moves the
     * display. Returns null when the display is seen nearly edge-on, where the pointer cannot be followed.
     */
    public static LcdDrag begin(DisplayPanel panel, float top, float bottom, int layer, int handleX, int handleY,
                                Vector3f origin, Vector3f direction) {
        var local = LcdRenderer.rotation(panel);
        var drag = new LcdDrag(panel, LcdRenderer.mountOrigin(panel, top, bottom, local, layer),
                LcdRenderer.mountRotation(top, bottom).mul(local), handleX, handleY, null);
        var grab = drag.onPlane(origin, direction);
        return grab == null ? null : new LcdDrag(panel, drag.center, drag.rotation, handleX, handleY, grab);
    }

    /** Where the ray meets the display's plane, along the display's own axes from its centre. */
    private Vector3f onPlane(Vector3f origin, Vector3f direction) {
        var normal = rotation.transform(new Vector3f(0, 0, 1));
        float facing = direction.dot(normal);
        if (Math.abs(facing) < 0.05f) return null;
        float distance = new Vector3f(center).sub(origin).dot(normal) / facing;
        var hit = new Vector3f(direction).mul(distance).add(origin).sub(center);
        return rotation.transformInverse(hit);
    }

    /** The display with the pointer on this ray; sizes and positions snap to {@code step} sixteenths. */
    public DisplayPanel to(Vector3f origin, Vector3f direction, float step) {
        var point = onPlane(origin, direction);
        if (point == null) return start;
        float dx = point.x - grab.x;
        float dy = point.y - grab.y;
        float width = start.width();
        float height = start.height();
        Vector3f shift;
        if (handleX == 0 && handleY == 0) {
            shift = rotation.transform(new Vector3f(dx, dy, 0));
            shift.set(snap(shift.x, step), snap(shift.y, step), 0);
        } else {
            width = Mth.clamp(snap(width + handleX * dx, step), 0.5f, 64);
            height = Mth.clamp(snap(height + handleY * dy, step), 0.5f, 64);
            // The opposite edge stays where it is, so the centre moves by half the change.
            shift = rotation.transform(new Vector3f(handleX * (width - start.width()) / 2, handleY * (height - start.height()) / 2, 0));
        }
        // The mount's own x runs against the display's x coordinate.
        return start.withGeometry(Mth.clamp(start.x() - shift.x, -32, 48), Mth.clamp(start.y() + shift.y, -32, 48), width, height);
    }

    /**
     * How far a pointer movement of (dx, dy) pixels carries a point along an axis, in the axis's own units. The axis is
     * given as the view shows it; the view has no perspective, so the answer does not depend on where the point is.
     * NaN when the axis points nearly at the viewer and cannot be followed.
     */
    public static float along(Vector3f axis, double dx, double dy) {
        float seen = axis.x * axis.x + axis.y * axis.y;
        if (seen < 0.04f * axis.lengthSquared()) {
            return Float.NaN;
        }
        return (float) (dx * axis.x + dy * axis.y) / seen;
    }

    private static float snap(float value, float step) {
        return Math.round(value / step) * step;
    }
}
