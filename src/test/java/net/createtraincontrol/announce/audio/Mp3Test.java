package net.createtraincontrol.announce.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;

import org.junit.jupiter.api.Test;

class Mp3Test {
    @Test
    void anMp3BecomesAMonoWavOfTheSameLengthAndPitch() throws Exception {
        byte[] mp3;
        try (InputStream in = Mp3Test.class.getResourceAsStream("/announce/sine440.mp3")) {
            mp3 = in.readAllBytes();
        }
        assertTrue(Mp3.is(mp3));
        byte[] wav = Mp3.toWav(mp3);
        assertEquals("wav", AudioStore.format(wav));
        var pcm = ClipDecoder.decode(wav);
        assertEquals(1, pcm.format().getChannels());
        assertEquals(44100f, pcm.format().getSampleRate());
        // one second of a 440 Hz tone (the encoder adds a little padding)
        assertTrue(Math.abs(pcm.seconds() - 1.0) < 0.15, "seconds " + pcm.seconds());
        int crossings = 0;
        byte[] b = pcm.bytes();
        short previous = 0;
        // bytes 8820.. are 0.1 s in; 70560 bytes are 0.8 s of 16-bit mono at 44.1 kHz
        for (int i = 8820; i + 1 < b.length && i < 8820 + 70560; i += 2) {
            short sample = (short) ((b[i] & 0xFF) | b[i + 1] << 8);
            if (previous < 0 && sample >= 0) {
                crossings++;
            }
            previous = sample;
        }
        // about 440 rising zero crossings a second over the 0.8 s looked at
        assertTrue(Math.abs(crossings - 440 * 0.8) < 30, "crossings " + crossings);
    }

    @Test
    void mpeg2LowRateMp3IsRejectedAsAnUnsupportedFormat() throws Exception {
        byte[] mp3;
        try (InputStream in = Mp3Test.class.getResourceAsStream("/announce/sine440_mpeg2.mp3")) {
            mp3 = in.readAllBytes();
        }
        assertTrue(Mp3.is(mp3));
        var e = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> Mp3.toWav(mp3));
        assertEquals("format", e.getMessage());
    }

    @Test
    void wavAndOggAreNotMp3() {
        assertTrue(!Mp3.is("RIFF....WAVE".getBytes()));
        assertTrue(!Mp3.is("OggS".getBytes()));
    }
}
