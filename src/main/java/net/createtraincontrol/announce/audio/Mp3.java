package net.createtraincontrol.announce.audio;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import net.createtraincontrol.thirdparty.javamp3.Sound;

/**
 * MP3 files are turned into mono 16-bit WAV before they are sent to the world, so the store and playback keep to WAV
 * and Ogg. A WAV over {@link AudioStore#MAX_FILE_BYTES} is resampled at half the rate until it fits (down to 11 kHz).
 */
public final class Mp3 {
    private static final int MIN_RATE = 11025;

    private Mp3() {
    }

    /** Whether {@code data} looks like an MP3: an ID3 tag or an MPEG audio frame header. */
    public static boolean is(byte[] data) {
        if (data.length >= 3 && data[0] == 'I' && data[1] == 'D' && data[2] == '3') {
            return true;
        }
        return data.length >= 2 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xE0) == 0xE0;
    }

    /** The bytes to store for the file at {@code path}: a WAV or Ogg as it is, an MP3 as WAV. */
    public static byte[] storable(Path path) throws IOException {
        byte[] data = Files.readAllBytes(path);
        return AudioStore.format(data) == null && is(data) ? toWav(data) : data;
    }

    /** Decodes an MP3 to mono 16-bit little-endian WAV. */
    public static byte[] toWav(byte[] mp3) throws IOException {
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        int rate;
        boolean stereo;
        try (Sound sound = new Sound(new ByteArrayInputStream(mp3))) {
            sound.decodeFullyInto(pcm);
            rate = sound.getSamplingFrequency();
            stereo = sound.isStereo();
        } catch (RuntimeException e) {
            throw new IOException("format", e);
        }
        short[] samples = mono(pcm.toByteArray(), stereo);
        if (samples.length == 0) {
            throw new IOException("format");
        }
        while (44L + samples.length * 2L > AudioStore.MAX_FILE_BYTES) {
            if (rate / 2 < MIN_RATE) {
                throw new IOException("size");
            }
            samples = halve(samples);
            rate /= 2;
        }
        return wav(samples, rate);
    }

    private static short[] mono(byte[] pcm, boolean stereo) {
        ByteBuffer in = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        int frames = pcm.length / (stereo ? 4 : 2);
        short[] out = new short[frames];
        for (int i = 0; i < frames; i++) {
            out[i] = stereo ? (short) ((in.getShort() + in.getShort()) / 2) : in.getShort();
        }
        return out;
    }

    /** Half the rate: each pair of samples averaged (enough of a low-pass for announcements). */
    private static short[] halve(short[] samples) {
        short[] out = new short[samples.length / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (short) ((samples[2 * i] + samples[2 * i + 1]) / 2);
        }
        return out;
    }

    static byte[] wav(short[] samples, int rate) {
        ByteBuffer out = ByteBuffer.allocate(44 + samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        out.put("RIFF".getBytes()).putInt(36 + samples.length * 2).put("WAVE".getBytes());
        out.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2)
            .putShort((short) 2).putShort((short) 16);
        out.put("data".getBytes()).putInt(samples.length * 2);
        for (short sample : samples) {
            out.putShort(sample);
        }
        return out.array();
    }
}
