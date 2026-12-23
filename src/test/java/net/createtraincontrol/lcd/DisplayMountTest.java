package net.createtraincontrol.lcd;

import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.createtraincontrol.lcd.client.TrainDataClient;
import net.createtraincontrol.lcd.client.LcdRenderer;
import net.createtraincontrol.lcd.train.DisplayMount;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DisplayMountTest {
    @Test
    void locatesTheMountFromTheBogeyCenterlineForAllAssemblyDirections() {
        for (Direction forward : Direction.Plane.HORIZONTAL) {
            Direction assembly = forward.getOpposite();
            BlockPos center = BlockPos.ZERO.relative(assembly, 12).above(3);
            assertEquals("center", DisplayMount.side(assembly, center));
            assertEquals("left", DisplayMount.side(assembly, center.relative(forward.getCounterClockWise(), 2)));
            assertEquals("right", DisplayMount.side(assembly, center.relative(forward.getClockWise(), 2)));
        }
        assertNull(DisplayMount.side(null, BlockPos.ZERO));
        assertNull(DisplayMount.side(Direction.UP, BlockPos.ZERO));
        assertEquals("left", DisplayMount.data("left", 7).get("travelSide").getAsString());
        assertEquals("right", DisplayMount.data("left", -7).get("travelSide").getAsString());
        assertEquals("left", DisplayMount.data("right", -7).get("travelSide").getAsString());
        assertEquals("center", DisplayMount.data("center", -7).get("travelSide").getAsString());
        assertTrue(DisplayMount.data("left", 0).get("travelSide").isJsonNull());
        assertTrue(DisplayMount.data(null, 7).get("travelSide").isJsonNull());
    }

    @Test
    void locatesSeparatePanelsOnOneMountUsingTheSameTransformAsTheRenderer() {
        var left = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 24, 8, 14, 7, 0, 0, 0);
        var right = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, -8, 8, 14, 7, 0, 0, 0);
        assertEquals("left", DisplayMount.side(Direction.SOUTH, LcdRenderer.panelOffset(left, Direction.NORTH, 4, 4)));
        assertEquals("right", DisplayMount.side(Direction.SOUTH, LcdRenderer.panelOffset(right, Direction.NORTH, 4, 4)));
        assertEquals("right", DisplayMount.side(Direction.SOUTH, LcdRenderer.panelOffset(left, Direction.SOUTH, 4, 4)));
        assertEquals("center", DisplayMount.side(Direction.SOUTH, LcdRenderer.panelOffset(DisplayPanel.DEFAULT, Direction.NORTH, 4, 4)));
        var raised = new DisplayPanel(DisplayPanel.DEFAULT_CONTENT, 8, 24, 14, 7, 0, 0, 0);
        assertEquals("right", DisplayMount.side(Direction.WEST, LcdRenderer.panelOffset(raised, Direction.UP, 4, 4)));
        assertEquals("left", DisplayMount.side(Direction.WEST, LcdRenderer.panelOffset(raised, Direction.DOWN, 4, 4)));
        assertEquals("center", DisplayMount.side(Direction.WEST, LcdRenderer.panelOffset(DisplayPanel.DEFAULT, Direction.UP, 4, 4)));
        assertEquals("left", DisplayMount.side(Direction.WEST, LcdRenderer.panelOffset(DisplayPanel.DEFAULT, Direction.UP, 12, 0)));
        assertEquals("right", DisplayMount.side(Direction.WEST, LcdRenderer.panelOffset(DisplayPanel.DEFAULT, Direction.UP, 0, 12)));
        // A sideways LCD in the centre column is on the side it faces, whatever the mount depth.
        for (int depth : new int[] {1, 4, 12}) {
            assertEquals("left", DisplayMount.side(Direction.SOUTH, LcdRenderer.panelOffset(DisplayPanel.DEFAULT, Direction.WEST, depth, depth)));
            assertEquals("right", DisplayMount.side(Direction.SOUTH, LcdRenderer.panelOffset(DisplayPanel.DEFAULT, Direction.EAST, depth, depth)));
        }
    }

    @Test
    void separatesOppositeSidesWithoutChangingTheSharedCarriageData() {
        var base = new net.createtraincontrol.screen.client.ScreenContext("carriage-1", "{\"signedSpeedMps\":7,\"service\":{\"name\":\"快速\"}}");
        var left = TrainDataClient.forDisplay(base, "left");
        var right = TrainDataClient.forDisplay(base, "right");
        assertNotEquals(left.scope(), right.scope());
        assertEquals(left, TrainDataClient.forDisplay(base, "left"));
        var data = JsonParser.parseString(left.json()).getAsJsonObject();
        assertEquals("left", data.getAsJsonObject("display").get("side").getAsString());
        assertEquals("快速", data.getAsJsonObject("service").get("name").getAsString());
        assertFalse(JsonParser.parseString(base.json()).getAsJsonObject().has("display"));
        var reversed = TrainDataClient.forDisplay(new net.createtraincontrol.screen.client.ScreenContext(base.scope(), base.json().replace(":7", ":-7")), "left");
        assertEquals(left.scope(), reversed.scope());
        assertEquals("right", JsonParser.parseString(reversed.json()).getAsJsonObject().getAsJsonObject("display").get("travelSide").getAsString());
    }
}
