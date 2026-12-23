package net.createtraincontrol.screen;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

public final class ScreenDocument {
    public static final int MAX_BYTES = 4_194_304;
    public static final int CHUNK_BYTES = 24_576;
    private final byte[] bytes;
    private final String html;
    private final String hash;

    public ScreenDocument(byte[] bytes) {
        if (bytes.length == 0 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.size");
        try {
            html = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException exception) {
            throw new IllegalArgumentException("create_train_controlling_systems.lcd.designs.encoding", exception);
        }
        this.bytes = bytes;
        hash = hash(bytes);
    }

    public String html() { return html; }
    public String hash() { return hash; }
    public int size() { return bytes.length; }
    public byte[] bytes() { return bytes; }

    public byte[] chunk(int offset) {
        return Arrays.copyOfRange(bytes, offset, Math.min(bytes.length, offset + CHUNK_BYTES));
    }

    public static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
