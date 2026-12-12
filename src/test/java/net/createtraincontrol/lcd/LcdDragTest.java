package net.createtraincontrol.lcd;

import net.createtraincontrol.lcd.client.LcdDrag;
import net.createtraincontrol.lcd.client.LcdRenderer;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LcdDragTest {
    private static final Vector3f AHEAD = new Vector3f(0, 0, 1);

    /** A corner or edge midpoint of a display in the mount's own frame. */
    private static Vector3f handle(DisplayPanel panel, float top, float bottom, int x, int y) {
        var local = LcdRenderer.rotation(panel);
        return LcdRenderer.mountRotation(top, bottom).mul(local).transform(new Vector3f(x * panel.width() / 2, y * panel.height() / 2, 0))
                .add(LcdRenderer.mountOrigin(panel, top, bottom, local));
    }

    private static Vector3f eye(Vector3f point, float dx, float dy) {
        return new Vector3f(point.x + dx, point.y + dy, -100);
    }

    @Test
    void movingFollowsThePointerOnAFlatAndOnASlopedMount() {
        for (int top : new int[] {4, 12}) {
            int bottom = top == 4 ? 4 : 0;
            var center = handle(DisplayPanel.DEFAULT, top, bottom, 0, 0);
            var drag = LcdDrag.begin(DisplayPanel.DEFAULT, top, bottom, 0, 0, 0, eye(center, 0, 0), AHEAD);
            // The mount's own x runs to the viewer's left.
            var moved = drag.to(eye(center, 3, 2), AHEAD, 1);
            assertEquals(5, moved.x());
            assertEquals(10, moved.y());
            assertEquals(14, moved.width());
        }
    }

    @Test
    void resizingKeepsTheOppositeEdgeInPlace() {
        var rolled = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 10, 6, 12, 6, 0, 0, 90);
        for (DisplayPanel panel : new DisplayPanel[] {DisplayPanel.DEFAULT, rolled}) {
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    if (x == 0 && y == 0) continue;
                    var grabbed = handle(panel, 4, 4, x, y);
                    var drag = LcdDrag.begin(panel, 4, 4, 0, x, y, eye(grabbed, 0, 0), AHEAD);
                    // Pull the handle four sixteenths outward along each of its axes.
                    var outward = LcdRenderer.rotation(panel).transform(new Vector3f(x * 4, y * 4, 0));
                    var resized = drag.to(eye(grabbed, outward.x, outward.y), AHEAD, 1);
                    assertEquals(panel.width() + Math.abs(x) * 4, resized.width(), 0.0001f);
                    assertEquals(panel.height() + Math.abs(y) * 4, resized.height(), 0.0001f);
                    var before = handle(panel, 4, 4, -x, -y);
                    var after = handle(resized, 4, 4, -x, -y);
                    assertEquals(before.x, after.x, 0.0001f);
                    assertEquals(before.y, after.y, 0.0001f);
                }
            }
        }
    }

    @Test
    void sizesSnapAndStayInsideTheAllowedRange() {
        var grabbed = handle(DisplayPanel.DEFAULT, 4, 4, 1, 0);
        var drag = LcdDrag.begin(DisplayPanel.DEFAULT, 4, 4, 0, 1, 0, eye(grabbed, 0, 0), AHEAD);
        // The right edge is at the viewer's left, so pulling it left widens the display.
        assertEquals(16.5f, drag.to(eye(grabbed, 2.6f, 0), AHEAD, 0.5f).width());
        assertEquals(17, drag.to(eye(grabbed, 2.6f, 0), AHEAD, 1).width());
        assertEquals(0.5f, drag.to(eye(grabbed, -40, 0), AHEAD, 1).width());
        assertEquals(64, drag.to(eye(grabbed, 90, 0), AHEAD, 1).width());
    }

    @Test
    void aPointerMovementIsMeasuredAlongAnAxisAsTheViewShowsIt() {
        // Eight pixels a unit, lying across the screen.
        assertEquals(2, LcdDrag.along(new Vector3f(8, 0, 0), 16, 5));
        assertEquals(1, LcdDrag.along(new Vector3f(3, 4, 0), 3, 4));
        assertEquals(0, LcdDrag.along(new Vector3f(3, 4, 0), -4, 3));
        // Turned away from the screen the axis looks shorter, so the same movement carries further.
        assertEquals(4, LcdDrag.along(new Vector3f(4, 0, 6.9f), 16, 0));
        assertTrue(Float.isNaN(LcdDrag.along(new Vector3f(0, 0, 8), 16, 0)));
        assertTrue(Float.isNaN(LcdDrag.along(new Vector3f(1, 0, 8), 16, 0)));
    }

    @Test
    void aDisplaySeenEdgeOnCannotBeDragged() {
        var center = handle(DisplayPanel.DEFAULT, 4, 4, 0, 0);
        assertNull(LcdDrag.begin(DisplayPanel.DEFAULT, 4, 4, 0, 0, 0, eye(center, 0, 0), new Vector3f(1, 0, 0)));
    }
}
