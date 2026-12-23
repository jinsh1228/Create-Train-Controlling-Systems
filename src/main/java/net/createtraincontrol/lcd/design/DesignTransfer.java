package net.createtraincontrol.lcd.design;

import net.createtraincontrol.screen.ScreenDocument;

import java.io.ByteArrayOutputStream;

public final class DesignTransfer {
    private final int size;
    private final String hash;
    private final ByteArrayOutputStream bytes;

    public DesignTransfer(int size, String hash) {
        if (size <= 0 || size > ScreenDocument.MAX_BYTES || !hash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.size");
        }
        this.size = size;
        this.hash = hash;
        bytes = new ByteArrayOutputStream(Math.min(size, ScreenDocument.CHUNK_BYTES));
    }

    public int offset() { return bytes.size(); }
    public boolean complete() { return bytes.size() == size; }

    public void append(int offset, byte[] chunk) {
        if (offset != bytes.size() || chunk.length == 0 || chunk.length > size - offset) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.transfer_failed");
        bytes.writeBytes(chunk);
    }

    public ScreenDocument finish() {
        if (!complete()) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.transfer_failed");
        var document = new ScreenDocument(bytes.toByteArray());
        if (!document.hash().equals(hash)) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.transfer_failed");
        return document;
    }
}
