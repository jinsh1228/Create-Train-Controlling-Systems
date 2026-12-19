package net.createtraincontrol.lcd;

import net.createtraincontrol.lcd.block.LcdBlock;
import net.createtraincontrol.lcd.client.LcdRenderer;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LcdMountTest {
    @Test
    void mountFollowsTheScreenWidthAndPosition() {
        var wide = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 8, 48, 9, 0, 0, 0);
        var offset = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 32, 8, 8, 4, 0, 0, 0);
        assertEquals(new LcdMountBounds(-17, 37, 3, 13), LcdMountBounds.of(List.of(wide, offset)));
    }

    @Test
    void mountReachesUnderAPrintedScreenAndBehindAnLcdScreen() {
        var sign = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 13.25f, 46, 4.5f, 0, 0, 0, 0, 0, true);
        assertEquals(new LcdMountBounds(-16, 32, 3, 16.5f), LcdMountBounds.of(List.of(sign)));
        assertEquals(new LcdMountBounds(-16, 32, 3, 16), LcdMountBounds.of(List.of(sign.withPrinted(false))));
    }

    @Test
    void mountKeepsItsDefaultWidthAndFitsAFourBlockScreen() {
        var wide = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 8, 64, 9, 0, 0, 0);
        assertEquals(new LcdMountBounds(0, 16, 3, 13), LcdMountBounds.of(List.of(DisplayPanel.DEFAULT)));
        assertEquals(new LcdMountBounds(-25, 41, 3, 13), LcdMountBounds.of(List.of(wide)));
    }

    @Test
    void aFrameSetByHandIsDraggedByItsEdgesAndEndsWhereASlopedFrontMeetsTheWall() {
        var frame = LcdMountBounds.DEFAULT;
        // The mount's own +x edge is the display x minimum: carrying it along the mount's own x lowers that minimum.
        assertEquals(new LcdMountBounds(-3, 16, 3, 13), frame.drag(1, 0, 3.4f, 9, 1));
        assertEquals(new LcdMountBounds(0, 12.5f, 3, 20.5f), frame.drag(-1, 1, 3.4f, 7.6f, 0.5f));
        // An edge stops half a sixteenth before the opposite one, and a direction that cannot be followed is left alone.
        assertEquals(new LcdMountBounds(0, 16, 12.5f, 13), frame.drag(1, -1, Float.NaN, 40, 1));

        // The widest extent the displays can ask for may be dragged and sent to the server.
        var widest = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, -32, 8, 64, 64, 0, 0, 45, 16, 0);
        assertTrue(frame.valid() && LcdMountBounds.of(List.of(widest)).valid());
        assertFalse(new LcdMountBounds(0, Float.NaN, 3, 13).valid());
        assertFalse(new LcdMountBounds(0, 0.4f, 3, 13).valid());
        assertFalse(new LcdMountBounds(0, 16, 3, 113).valid());

        // Depth 12 at y = 13 and 0 at y = 3: below y = 3 the mount would have negative depth.
        var tall = new LcdMountBounds(0, 16, -5, 20);
        assertEquals(new LcdMountBounds(0, 16, 3, 20), tall.clip(12, 0));
        assertEquals(new LcdMountBounds(0, 16, -5, 13), tall.clip(0, 12));
        assertEquals(tall, tall.clip(4, 4));
        // Depth 8 at y = 13 and 4 at y = 3 reaches zero at y = -7.
        assertEquals(-7, new LcdMountBounds(0, 16, -20, 20).clip(8, 4).minY(), 0.0001f);
    }

    @Test
    void mountFitsTheTurnedScreenHousing() {
        var turned = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 3, 8, 14, 7, 90, 0, 0, 8, 0);
        var rolled = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 14, 8, 4, 14, 0, 0, 90);
        var bounds = LcdMountBounds.of(List.of(turned, rolled));
        assertEquals(-5.5f, bounds.minX(), 0.0001f);
        assertEquals(22, bounds.maxX(), 0.0001f);
    }

    @Test
    void displaysFollowTheSameSlopedFrontAtDifferentHeights() {
        for (int top : new int[] {0, 12}) {
            int bottom = 12 - top;
            float rear = LcdBlock.backZ(top, bottom);
            assertEquals(bottom, rear - LcdBlock.frontZ(3, top, bottom), 0.0001f);
            assertEquals(top, rear - LcdBlock.frontZ(13, top, bottom), 0.0001f);
            var lower = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 5, 4, 8, 4, 0, 0, 0);
            var upper = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 12, 12, 8, 4, 0, 0, 0);
            var lowerOrigin = LcdRenderer.mountOrigin(lower, top, bottom, LcdRenderer.rotation(lower));
            var upperOrigin = LcdRenderer.mountOrigin(upper, top, bottom, LcdRenderer.rotation(upper));
            var normal = LcdRenderer.mountRotation(top, bottom).transform(new Vector3f(0, 0, 1));
            assertEquals(0, normal.dot(upperOrigin.sub(lowerOrigin)), 0.0001f);
            var front = new Vector3f(lowerOrigin.x, lower.y(), LcdBlock.frontZ(lower.y(), top, bottom));
            assertEquals(-0.051f, normal.dot(lowerOrigin.sub(front)), 0.0001f);
        }
    }

    @Test
    void mountBackLiesOnTheBackFaceOfItsBlockForEveryDepth() {
        for (int top = 0; top <= 12; top++) {
            for (int bottom = 0; bottom <= 12; bottom++) {
                assertEquals(16, LcdBlock.backZ(top, bottom));
                assertEquals(16 - bottom, LcdBlock.frontZ(3, top, bottom), 0.0001f);
                assertEquals(16 - top, LcdBlock.frontZ(13, top, bottom), 0.0001f);
            }
        }
    }

    @Test
    void displayHousingTouchesTheMountWithoutClipping() {
        for (float thickness : new float[] {0, 2}) {
            for (float yaw : new float[] {0, 40, 120}) {
                var panel = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 8, 14, 7, yaw, 20, 15, thickness, 0);
                var rotation = LcdRenderer.rotation(panel);
                float farthest = Float.NEGATIVE_INFINITY;
                for (float x : new float[] {-panel.width() / 2 - 0.5f, panel.width() / 2 + 0.5f}) {
                    for (float y : new float[] {-panel.height() / 2 - 0.5f, panel.height() / 2 + 0.5f}) {
                        for (float z : new float[] {0, 0.05f, thickness}) {
                            farthest = Math.max(farthest, rotation.transform(new Vector3f(x, y, z)).z);
                        }
                    }
                }
                assertEquals(4 - 0.001f, LcdRenderer.frontZ(panel, rotation) + farthest, 0.0001f);
            }
        }
    }

    @Test
    void overlappingDisplaysUseTheSameLayerOffsetOnTheSlopedMount() {
        var panel = DisplayPanel.DEFAULT;
        var rotation = LcdRenderer.rotation(panel);
        var first = LcdRenderer.mountOrigin(panel, 0, 12, rotation, 0);
        var last = LcdRenderer.mountOrigin(panel, 0, 12, rotation, 7);
        var normal = LcdRenderer.mountRotation(0, 12).transform(new Vector3f(0, 0, 1));
        assertEquals(-0.28f, normal.dot(last.sub(first)), 0.0001f);
    }

    @Test
    void onlyOverlappingDisplaysNeedLayerSeparation() {
        var left = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 2, 8, 4, 4, 0, 0, 0, 2, 0);
        var right = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 14, 8, 4, 4, 0, 0, 0, 2, 0);
        var angled = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 2, 8, 4, 4, 20, 0, 0, 2, 0);
        assertArrayEquals(new int[] {0, 0, 1, 2, 0}, LcdRenderer.layers(List.of(left, right, left, left, angled)));
        var first = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 8, 0.5f, 64, 0, 0, 45);
        var second = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 18, 18, 0.5f, 64, 0, 0, 45);
        assertArrayEquals(new int[] {0, 1}, LcdRenderer.layers(List.of(first, second)));
        var thin = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 8, 14, 7, 0, 0, 0, 0, 0);
        var thick = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 8, 14, 7, 0, 0, 0, 2, -1.95f);
        assertArrayEquals(new int[] {0, 1}, LcdRenderer.layers(List.of(thin, thick)));
    }

    @Test
    void screenBackgroundFollowsBrightness() {
        assertEquals(0xff000000, LcdRenderer.screenBackground(0));
        assertEquals(0xff081014, LcdRenderer.screenBackground(50));
        assertEquals(0xff102029, LcdRenderer.screenBackground(100));
    }
}
