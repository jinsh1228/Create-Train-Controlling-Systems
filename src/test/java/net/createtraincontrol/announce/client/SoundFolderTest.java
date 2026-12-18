package net.createtraincontrol.announce.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SoundFolderTest {
    @Test
    void freeNameCounts(@TempDir Path dir) throws IOException {
        assertEquals(dir.resolve("a.wav"), SoundFolder.freeName(dir, "a.wav"));
        Files.writeString(dir.resolve("a.wav"), "x");
        assertEquals(dir.resolve("a (2).wav"), SoundFolder.freeName(dir, "a.wav"));
        Files.writeString(dir.resolve("a (2).wav"), "x");
        assertEquals(dir.resolve("a (3).wav"), SoundFolder.freeName(dir, "a.wav"));
    }

    @Test
    void scanKeepsOnlySoundFiles(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("b.OGG"), "x");
        Files.writeString(dir.resolve("a.wav"), "y");
        Files.writeString(dir.resolve("c.txt"), "z");
        Files.createDirectories(dir.resolve("sub"));
        Files.writeString(dir.resolve("sub/d.wav"), "w");
        assertEquals(java.util.List.of("a.wav", "b.OGG", "sub/d.wav"), SoundFolder.scan(dir).stream().map(SoundFolder.LocalSound::name).toList());
    }
}
