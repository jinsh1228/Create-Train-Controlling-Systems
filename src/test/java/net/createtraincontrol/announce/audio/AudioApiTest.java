package net.createtraincontrol.announce.audio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

import org.junit.jupiter.api.Test;

import io.netty.buffer.Unpooled;
import net.minecraft.world.phys.Vec3;

class AudioApiTest {
    private static byte[] wav(int channels, int frames) throws IOException {
        byte[] pcm = new byte[frames * channels * 2];
        for (int f = 0; f < frames; f++) {
            for (int c = 0; c < channels; c++) {
                short v = (short) (c == 0 ? 1000 : 3000);
                pcm[(f * channels + c) * 2] = (byte) v;
                pcm[(f * channels + c) * 2 + 1] = (byte) (v >> 8);
            }
        }
        AudioFormat format = new AudioFormat(8000, 16, channels, true, false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        AudioSystem.write(new AudioInputStream(new java.io.ByteArrayInputStream(pcm), format, frames),
                AudioFileFormat.Type.WAVE, out);
        return out.toByteArray();
    }

    private static byte[] tone() throws IOException {
        try (var in = AudioApiTest.class.getResourceAsStream("/announce/tone.ogg")) {
            return in.readAllBytes();
        }
    }

    @Test
    void recognisesFormatsByContent() throws IOException {
        assertEquals("wav", AudioStore.format(wav(1, 80)));
        assertEquals("ogg", AudioStore.format(tone()));
        assertNull(AudioStore.format("not audio at all".getBytes()));
        assertNull(AudioStore.format(new byte[3]));
    }

    @Test
    void wavLengthComesFromItsHeader() throws IOException {
        assertEquals(1.0f, AudioStore.wavSeconds(wav(1, 8000)), 1e-3);
        assertEquals(0f, AudioStore.wavSeconds(new byte[]{1, 2, 3}), 0);
    }

    @Test
    void idsAreHashesAndNeverPaths() {
        String id = AudioStore.sha256("x".getBytes());
        assertTrue(AudioStore.isId(id));
        assertFalse(AudioStore.isId("../" + id));
        assertFalse(AudioStore.isId(id.toUpperCase()));
        assertFalse(AudioStore.isId(null));
    }

    @Test
    void namesLoseSeparatorsAndControlCharacters() {
        assertEquals("..chime.wav", AudioStore.cleanName("../\nchime.wav"));
        assertEquals(AudioStore.MAX_NAME_LENGTH, AudioStore.cleanName("a".repeat(500)).length());
    }

    @Test
    void stereoIsAveragedToMono() throws IOException {
        ClipDecoder.Pcm pcm = ClipDecoder.decode(wav(2, 80));
        assertEquals(1, pcm.format().getChannels());
        assertEquals(160, pcm.bytes().length);
        assertEquals(2000, (short) ((pcm.bytes()[0] & 0xff) | (pcm.bytes()[1] << 8)));
        assertEquals(0.01, pcm.seconds(), 1e-6);
    }

    @Test
    void monoWavDecodesUntouched() throws IOException {
        ClipDecoder.Pcm pcm = ClipDecoder.decode(wav(1, 80));
        assertEquals(160, pcm.bytes().length);
        assertEquals(1000, (short) ((pcm.bytes()[0] & 0xff) | (pcm.bytes()[1] << 8)));
    }

    @Test
    void oggLengthComesFromItsLastPage() throws IOException {
        ClipDecoder.Pcm pcm = ClipDecoder.decode(tone());
        float decoded = pcm.bytes().length / (pcm.format().getFrameSize() * pcm.format().getFrameRate());
        assertEquals(decoded, AudioStore.oggSeconds(tone()), 0.05f);
    }

    @Test
    void oggDecodes() throws IOException {
        ClipDecoder.Pcm pcm = ClipDecoder.decode(tone());
        assertTrue(pcm.bytes().length > 0);
        assertEquals(1, pcm.format().getChannels());
    }

    @Test
    void anchorsSurviveTheWire() {
        for (Anchor anchor : List.of(new Anchor.Fixed(new Vec3(1, 2, 3)), new Anchor.Listener(),
                new Anchor.Carriages(List.of(new Anchor.Carriage(7, List.of(new Vec3(0.5, 1, 2))))))) {
            var buf = Unpooled.buffer();
            Anchor.CODEC.encode(buf, anchor);
            assertEquals(anchor, Anchor.CODEC.decode(buf));
        }
    }

    @Test
    void clipPacketsSurviveTheWire() {
        var play = new AudioPackets.PlayClip("k", AudioStore.sha256(new byte[]{1}), 0.5f, 30, new Anchor.Listener());
        var buf = Unpooled.buffer();
        AudioPackets.PlayClip.CODEC.encode(buf, play);
        assertEquals(play, AudioPackets.PlayClip.CODEC.decode(buf));
        var chunk = new AudioPackets.FileChunk("id", 1, 2, new byte[]{1, 2, 3});
        buf = Unpooled.buffer();
        AudioPackets.FileChunk.CODEC.encode(buf, chunk);
        var decoded = AudioPackets.FileChunk.CODEC.decode(buf);
        assertArrayEquals(chunk.data(), decoded.data());
    }
}
