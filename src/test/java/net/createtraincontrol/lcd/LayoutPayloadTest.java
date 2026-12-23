package net.createtraincontrol.lcd;

import net.createtraincontrol.screen.DisplayContent;

import java.util.List;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.createtraincontrol.lcd.network.SetLayoutPayload;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LayoutPayloadTest {
    @Test
    void roundTripRetainsDraftAndReusesOriginalDataWithoutGrantingNewDataPermission() {
        var original = List.of(DisplayPanel.DEFAULT.withContent(new DisplayContent("custom:screen", "{\"private\":7}")));
        var bound = new DisplayPanel(new DisplayContent("create_train_controlling_systems:departures",
                "{\"station\":{\"kind\":\"name\",\"value\":\"中央駅\"}}"), 4, 10, 20, 8, 12, 16, 4, 1, -2);
        var payload = SetLayoutPayload.create(new BlockPos(5, 64, -2), original, List.of(original.getFirst(), bound), 4, 2, 4, 3,
                null, null, null, 35, 1, new LcdMountBounds(-8, 40, -2.5f, 20), 9);
        var buffer = Unpooled.buffer();
        try {
            SetLayoutPayload.CODEC.encode(buffer, payload);
            assertEquals(payload, SetLayoutPayload.CODEC.decode(buffer));
            assertEquals(0, payload.entries().getFirst().source());
            assertNull(payload.entries().getFirst().newData());
            assertEquals(-3, payload.entries().getLast().source());
            assertEquals(bound.content().data(), payload.entries().getLast().newData());
        } finally {
            buffer.release();
        }
    }

    @Test
    void decoderRejectsTooManyDisplaysBeforeReadingEntryData() {
        var payload = SetLayoutPayload.create(BlockPos.ZERO, List.of(), List.of(), 4, 4, 4, 4);
        var buffer = Unpooled.buffer();
        try {
            SetLayoutPayload.CODEC.encode(buffer, payload);
            buffer.setByte(buffer.writerIndex() - 1, DisplayPanel.MAX_PANELS + 1);
            assertThrows(DecoderException.class, () -> SetLayoutPayload.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class, () -> SetLayoutPayload.create(BlockPos.ZERO,
                List.of(), List.of(DisplayPanel.DEFAULT), 4, 0, 4, 0));
        assertThrows(IllegalArgumentException.class, () -> SetLayoutPayload.create(BlockPos.ZERO,
                List.of(), List.of(), 4, 4, 4, 4, null, null, null, 101, 0, null, 0));
        assertThrows(IllegalArgumentException.class, () -> SetLayoutPayload.create(BlockPos.ZERO,
                List.of(), List.of(), 4, 4, 4, 4, null, null, null, 100, 0, new LcdMountBounds(4, 4, 3, 13), 0));
        assertThrows(IllegalArgumentException.class, () -> SetLayoutPayload.create(BlockPos.ZERO,
                List.of(), List.of(), 4, 4, 4, 4, null, null, null, 100, 0, new LcdMountBounds(0, 16, Float.NaN, 13), 0));
    }
}
