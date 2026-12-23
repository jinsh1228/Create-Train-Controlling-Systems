package net.createtraincontrol.lcd;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.createtraincontrol.lcd.client.web.ServerScreens;
import net.createtraincontrol.lcd.design.DesignLibrary;
import net.createtraincontrol.lcd.design.DesignTransfer;
import net.createtraincontrol.screen.ScreenDocument;
import net.createtraincontrol.lcd.network.DesignPayloads;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ServerScreensTest {
    @Test
    void uploadsDownloadsInvalidatesRevisionsAndIgnoresStaleConnections() {
        var outgoing = new ArrayDeque<CustomPacketPayload>();
        var uploader = new ServerScreens(outgoing::add);
        assertNull(uploader.info(null));
        var document = new ScreenDocument(("<p>京浜東北線</p>".repeat(5000)).getBytes(StandardCharsets.UTF_8));
        var result = new AtomicReference<DesignPayloads.Ack>();
        uploader.upload("create_train_controlling_systems:line", "", "", document, result::set);
        var begin = (DesignPayloads.Begin) outgoing.remove();
        var transfer = new DesignTransfer(begin.size(), begin.hash());
        uploader.ack(new DesignPayloads.Ack(begin.request(), 0, "", ""));
        var owner = UUID.randomUUID();
        String id = DesignLibrary.id(owner, begin.source());
        while (!transfer.complete()) {
            var chunk = (DesignPayloads.Chunk) outgoing.remove();
            transfer.append(chunk.offset(), chunk.bytes());
            uploader.ack(new DesignPayloads.Ack(begin.request(), transfer.offset(), transfer.complete() ? id : "", ""));
        }
        assertEquals(document.hash(), transfer.finish().hash());
        assertEquals(id, result.get().id());
        assertFalse(uploader.busy());
        var library = new DesignLibrary();
        var design = library.publish(owner, "owner", begin.source(), "", "", transfer.finish(), false);
        var viewerOutgoing = new ArrayDeque<CustomPacketPayload>();
        var viewer = new ServerScreens(viewerOutgoing::add);
        viewer.catalog(new DesignPayloads.Catalog(List.of(DesignPayloads.Info.from(design))));
        assertNull(viewer.get(id));
        viewer.tick();
        while (!viewerOutgoing.isEmpty()) {
            var fetch = (DesignPayloads.Fetch) viewerOutgoing.remove();
            viewer.data(new DesignPayloads.Data(fetch.request(), id, document.hash(), document.size(), fetch.offset(), document.chunk(fetch.offset())));
        }
        assertEquals(document.html(), viewer.get(id).html());
        var changed = new ScreenDocument("changed".getBytes(StandardCharsets.UTF_8));
        design = library.publish(owner, "owner", begin.source(), id, document.hash(), changed, false);
        var catalog = new DesignPayloads.Catalog(List.of(DesignPayloads.Info.from(design)));
        viewer.catalog(catalog);
        assertNull(viewer.get(id));
        viewer.tick();
        var oldFetch = (DesignPayloads.Fetch) viewerOutgoing.remove();
        viewer.clear();
        assertTrue(viewer.list().isEmpty());
        viewer.catalog(catalog);
        viewer.get(id);
        viewer.tick();
        var currentFetch = (DesignPayloads.Fetch) viewerOutgoing.remove();
        assertNotEquals(oldFetch.request(), currentFetch.request());
        viewer.data(new DesignPayloads.Data(oldFetch.request(), id, changed.hash(), changed.size(), 0, changed.bytes()));
        assertNull(viewer.get(id));
        viewer.data(new DesignPayloads.Data(currentFetch.request(), id, changed.hash(), changed.size(), 0, changed.bytes()));
        assertEquals("changed", viewer.get(id).html());
        viewer.catalog(new DesignPayloads.Catalog(List.of(new DesignPayloads.Info(id, owner, "owner", "../bad", changed.hash(), changed.size()))));
        assertEquals(1, viewer.list().size());
        viewer.catalog(new DesignPayloads.Catalog(List.of()));
        assertNull(viewer.get(id));
    }
}
