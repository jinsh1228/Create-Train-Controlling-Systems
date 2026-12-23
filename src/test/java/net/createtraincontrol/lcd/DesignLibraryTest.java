package net.createtraincontrol.lcd;

import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.createtraincontrol.lcd.design.DesignLibrary;
import net.createtraincontrol.lcd.design.DesignTransfer;
import net.createtraincontrol.screen.ScreenDocument;
import net.createtraincontrol.lcd.network.DesignPayloads;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DesignLibraryTest {
    private static ScreenDocument document(String text) {
        return new ScreenDocument(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void separatesOwnersRejectsStaleUpdatesAndPersistsDocumentsLargerThanNbtStrings() {
        var library = new DesignLibrary();
        var owner = UUID.randomUUID();
        var other = UUID.randomUUID();
        var original = document("<p>京浜東北線</p>".repeat(8000));
        var first = library.publish(owner, "owner", "create_train_controlling_systems:line", "", "", original, false);
        var second = library.publish(other, "other", "create_train_controlling_systems:line", "", "", document("other"), false);
        assertNotEquals(first.id(), second.id());
        assertThrows(IllegalArgumentException.class, () -> library.publish(other, "other", first.source(), first.id(), original.hash(), original, false));
        assertThrows(IllegalArgumentException.class, () -> library.delete(other, first.id(), original.hash(), false));
        assertThrows(IllegalArgumentException.class, () -> library.publish(owner, "owner", first.source(), first.id(), "", original, false));
        var updated = library.publish(owner, "owner", first.source(), first.id(), original.hash(), document("new"), false);
        assertThrows(IllegalArgumentException.class, () -> library.delete(owner, first.id(), original.hash(), false));
        var administered = library.publish(other, "admin", first.source(), first.id(), updated.document().hash(), original, true);
        assertEquals(owner, administered.owner());
        assertEquals("owner", administered.ownerName());
        var loaded = DesignLibrary.load(library.save(new CompoundTag(), null), null);
        assertFalse(loaded.isDirty());
        assertEquals(original.html(), loaded.find(first.id()).document().html());
        assertEquals(second.owner(), loaded.find(second.id()).owner());
        loaded.delete(other, first.id(), original.hash(), true);
        assertNull(loaded.find(first.id()));
        assertEquals(1, loaded.list().size());
        assertThrows(IllegalArgumentException.class, () -> DesignLibrary.id(owner, "../invalid"));
        assertThrows(IllegalArgumentException.class, () -> DesignLibrary.id(owner, first.id()));
    }

    @Test
    void enforcesOwnerQuotaAndCountsReplacementsOnce() {
        var library = new DesignLibrary();
        var owner = UUID.randomUUID();
        var document = document("screen");
        for (int i = 0; i < DesignLibrary.MAX_OWNER_DESIGNS; i++) {
            library.publish(owner, "owner", "create_train_controlling_systems:screen" + i, "", "", document, false);
        }
        assertThrows(IllegalArgumentException.class, () -> library.publish(owner, "owner", "create_train_controlling_systems:excess", "", "", document, false));
        var first = library.list().getFirst();
        library.publish(owner, "owner", first.source(), first.id(), document.hash(), document("updated"), false);
        assertEquals(DesignLibrary.MAX_OWNER_DESIGNS, library.list().size());
        var largeLibrary = new DesignLibrary();
        var large = new ScreenDocument(new byte[ScreenDocument.MAX_BYTES]);
        for (int i = 0; i < 4; i++) largeLibrary.publish(owner, "owner", "create_train_controlling_systems:large" + i, "", "", large, false);
        assertThrows(IllegalArgumentException.class, () -> largeLibrary.publish(owner, "owner", "create_train_controlling_systems:extra", "", "", document, false));
    }

    @Test
    void validatesTransfersBeforePublishingAndKeepsPacketsBelowTheClientLimit() {
        var document = document("あ".repeat(30000));
        var transfer = new DesignTransfer(document.size(), document.hash());
        assertThrows(IllegalArgumentException.class, transfer::finish);
        assertThrows(IllegalArgumentException.class, () -> transfer.append(1, document.chunk(0)));
        while (!transfer.complete()) {
            int offset = transfer.offset();
            var buffer = Unpooled.buffer();
            try {
                DesignPayloads.Chunk.CODEC.encode(buffer, new DesignPayloads.Chunk(1, offset, document.chunk(offset)));
                assertTrue(buffer.readableBytes() < 32700);
                var decoded = DesignPayloads.Chunk.CODEC.decode(buffer);
                transfer.append(decoded.offset(), decoded.bytes());
            } finally {
                buffer.release();
            }
        }
        assertEquals(document.html(), transfer.finish().html());
        var corrupt = new DesignTransfer(1, document.hash());
        corrupt.append(0, new byte[]{65});
        assertThrows(IllegalArgumentException.class, corrupt::finish);
        assertThrows(IllegalArgumentException.class, () -> new ScreenDocument(new byte[]{(byte) 0xff}));
        assertThrows(IllegalArgumentException.class, () -> new ScreenDocument(new byte[ScreenDocument.MAX_BYTES + 1]));
        var buffer = Unpooled.buffer();
        try {
            ByteBufCodecs.VAR_INT.encode(buffer, DesignLibrary.MAX_DESIGNS + 1);
            assertThrows(RuntimeException.class, () -> DesignPayloads.Catalog.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
