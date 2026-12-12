package net.createtraincontrol.train.dispatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.netty.buffer.Unpooled;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload.Status;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload.View;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class DispatchPlanPayloadTest {
    @Test
    void everyEditorResultEncodesAndDecodesThroughTheReplyCodec() {
        for (var status : Status.values()) {
            var output = new View(new BlockPos(12, -60, -8), "{\"route\":\"本線\"}", status);
            var buffer = Unpooled.buffer();
            try {
                View.CODEC.encode(buffer, output);
                assertEquals(output, View.CODEC.decode(buffer), status::name);
                assertFalse(buffer.isReadable(), status::name);
            } finally {
                buffer.release();
            }
        }
    }
}
